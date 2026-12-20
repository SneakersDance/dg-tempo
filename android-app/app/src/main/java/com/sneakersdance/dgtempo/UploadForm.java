package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.content.Intent;
import android.text.InputType;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

/**
 * The share form: title, who can see it, how many people are on camera, and the three binding
 * statements (safety.md §1). Their text comes from the server, in English, because that version is
 * the one that counts; the upload button stays off until all three are ticked.
 */
final class UploadForm {
    private UploadForm() {}

    static void show(Activity a, File file, long durationMs) {
        Account acct = new Account(a);
        if (!acct.signedIn()) {
            Toast.makeText(a, R.string.up_sign_in_first, Toast.LENGTH_LONG).show();
            a.startActivity(new Intent(a, AccountActivity.class));
            return;
        }
        new Thread(() -> {
            try {
                JSONObject me = acct.me(), consent = acct.consent();
                a.runOnUiThread(() -> { if (!a.isFinishing()) build(a, acct, me, consent, file, durationMs); });
            } catch (Account.ApiError e) {
                String msg = AccountActivity.errorText(a, e);
                a.runOnUiThread(() -> {
                    Toast.makeText(a, msg, Toast.LENGTH_LONG).show();
                    if ("TERMS_REQUIRED".equals(e.code) || "UNAUTHORIZED".equals(e.code)) a.startActivity(new Intent(a, AccountActivity.class));
                });
            }
        }).start();
    }

    private static void build(Activity a, Account acct, JSONObject me, JSONObject consent, File file, long durationMs) {
        int pad = Math.round(16 * a.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        int text = ContextCompat.getColor(a, R.color.text), muted = ContextCompat.getColor(a, R.color.muted);

        java.util.function.Function<String, TextView> note = s -> {
            TextView t = new TextView(a); t.setText(s); t.setTextColor(muted); t.setTextSize(13); box.addView(t); return t;
        };
        if (!me.optBoolean("uploadsOpen")) note.apply(a.getString(R.string.up_err_closed));
        if (!me.optBoolean("emailVerified")) note.apply(a.getString(R.string.acct_err_verify));

        EditText title = new EditText(a);
        title.setHint(R.string.up_title_hint); title.setSingleLine(true); title.setTextColor(text);
        title.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
        box.addView(title);
        JSONObject profile = me.optJSONObject("profile");
        EditText handle = null;
        if (profile == null || profile.isNull("handle")) {
            handle = new EditText(a);
            handle.setHint(R.string.up_handle_hint); handle.setSingleLine(true); handle.setTextColor(text);
            box.addView(handle);
        }

        RadioGroup vis = new RadioGroup(a);
        int[][] opts = {{R.string.up_vis_public, 0}, {R.string.up_vis_uploaders, 1}, {R.string.up_vis_private, 2}};
        String[] keys = {"public", "uploaders", "private"};
        for (int[] o : opts) {
            RadioButton r = new RadioButton(a); r.setId(1000 + o[1]); r.setText(o[0]); r.setTextColor(text); vis.addView(r);
        }
        vis.check(1000);                                   // Public preselected (sharing.md)
        box.addView(vis);

        EditText people = new EditText(a);
        people.setHint(R.string.up_people_hint); people.setInputType(InputType.TYPE_CLASS_NUMBER); people.setText("1"); people.setTextColor(text);
        box.addView(people);

        note.apply(a.getString(R.string.up_binding_note));
        JSONArray st = consent.optJSONArray("statements");
        CheckBox[] boxes = new CheckBox[st == null ? 0 : st.length()];
        String[] ids = new String[boxes.length];
        for (int i = 0; i < boxes.length; i++) {
            JSONObject s = st.optJSONObject(i);
            ids[i] = s.optString("id");
            CheckBox c = new CheckBox(a);
            c.setText(s.optString("text")); c.setTextColor(text); c.setTextSize(13);
            c.setTextDirection(android.view.View.TEXT_DIRECTION_LTR);
            boxes[i] = c; box.addView(c);
        }
        note.apply(consent.optString("contentRules"));

        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        final EditText handleF = handle;
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(R.string.up_form_title)
                .setView(sv)
                .setPositiveButton(R.string.up_send, null)
                .setNegativeButton(R.string.up_cancel, null)
                .create();
        d.setOnShowListener(x -> {
            Button send = d.getButton(AlertDialog.BUTTON_POSITIVE);
            Runnable gate = () -> {
                boolean all = boxes.length == 3;
                for (CheckBox c : boxes) all &= c.isChecked();
                send.setEnabled(all && title.getText().toString().trim().length() > 0);
            };
            for (CheckBox c : boxes) c.setOnCheckedChangeListener((v, on) -> gate.run());
            title.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int st1, int c, int af) {}
                public void onTextChanged(CharSequence s, int st1, int b, int c) {}
                public void afterTextChanged(android.text.Editable e) { gate.run(); }
            });
            gate.run();
            send.setOnClickListener(v -> {
                send.setEnabled(false);
                int n;
                try { n = Integer.parseInt(people.getText().toString().trim()); } catch (NumberFormatException e) { n = 0; }
                final int peopleN = n;
                String h = handleF == null ? null : handleF.getText().toString().trim();
                new Thread(() -> {
                    try {
                        JSONObject c = new JSONObject().put("version", consent.optString("version"));
                        for (int i = 0; i < boxes.length; i++) c.put(ids[i], boxes[i].isChecked());
                        JSONObject body = new JSONObject()
                                .put("sizeBytes", file.length())
                                .put("durationSec", Math.max(1, durationMs / 1000.0))
                                .put("fileName", file.getName())
                                .put("title", title.getText().toString().trim())
                                .put("visibility", keys[vis.getCheckedRadioButtonId() - 1000])
                                .put("peopleOnCamera", peopleN)
                                .put("overlay", "cage")
                                .put("consent", c);
                        if (h != null && !h.isEmpty()) body.put("handle", h);
                        JSONObject r = acct.startUpload(body);
                        UploadService.start(a, r.getString("id"), r.getString("uploadUrl"), file, title.getText().toString().trim());
                        a.runOnUiThread(() -> { Toast.makeText(a, R.string.up_started, Toast.LENGTH_LONG).show(); d.dismiss(); });
                    } catch (Account.ApiError e) {
                        String msg = AccountActivity.errorText(a, e);
                        a.runOnUiThread(() -> { Toast.makeText(a, msg, Toast.LENGTH_LONG).show(); send.setEnabled(true); });
                    } catch (Exception e) {
                        a.runOnUiThread(() -> { Toast.makeText(a, R.string.acct_err_generic, Toast.LENGTH_LONG).show(); send.setEnabled(true); });
                    }
                }).start();
            });
        });
        d.show();
    }
}
