package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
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
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The share form: title, who can see it, how many people are on camera, and the three binding
 * statements (safety.md §1). The category is fixed by where the video comes from: a Chalk Cage
 * recording, or any video picked from the phone (TempoCategory). Their text comes from the server, in English, because that version is
 * the one that counts; the upload button stays off until all three are ticked.
 */
final class UploadForm {
    private UploadForm() {}

    /** What is being shared: a Chalk Cage recording (file), or a video picked from the phone (uri). */
    private static final class Source {
        File file;                 // the recording, or the copy of the picked video once made
        Uri uri;                   // the picked video; null for a recording
        long size, durationMs;
        String name, category;
        boolean handedOver;        // the upload owns the copy now
        final AtomicBoolean closed = new AtomicBoolean();
    }

    /** A Chalk Cage recording from files/recordings. */
    static void show(Activity a, File file, long durationMs) { show(a, file, durationMs, TempoCategory.CHALK_CAGE); }

    /** A recording from files/recordings, of a game with its own category (Chalk Cage or Trivia). */
    static void show(Activity a, File file, long durationMs, String category) {
        Source s = new Source();
        s.file = file; s.size = file.length(); s.durationMs = durationMs; s.name = file.getName(); s.category = TempoCategory.parse(category);
        show(a, s);
    }

    /** Any video from the phone (photo picker); copied into app storage when the member taps Upload. */
    static void show(Activity a, Uri uri, long durationMs, long size, String name) {
        Source s = new Source();
        s.uri = uri; s.size = size; s.durationMs = durationMs; s.name = name; s.category = TempoCategory.VIDEO;
        show(a, s);
    }

    private static void show(Activity a, Source src) {
        Account acct = new Account(a);
        if (!acct.signedIn()) {
            Toast.makeText(a, R.string.up_sign_in_first, Toast.LENGTH_LONG).show();
            a.startActivity(new Intent(a, AccountActivity.class));
            return;
        }
        new Thread(() -> {
            try {
                JSONObject me = acct.me(), consent = acct.consent();
                a.runOnUiThread(() -> { if (!a.isFinishing()) build(a, acct, me, consent, src); });
            } catch (Account.ApiError e) {
                String msg = AccountActivity.errorText(a, e);
                a.runOnUiThread(() -> {
                    Toast.makeText(a, msg, Toast.LENGTH_LONG).show();
                    if ("TERMS_REQUIRED".equals(e.code) || "UNAUTHORIZED".equals(e.code)) a.startActivity(new Intent(a, AccountActivity.class));
                });
            }
        }).start();
    }

    private static void build(Activity a, Account acct, JSONObject me, JSONObject consent, Source src) {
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

        TextView cat = new TextView(a);
        cat.setText(a.getString(R.string.up_category, a.getString(VideosTab.categoryName(src.category))));
        cat.setTextColor(text); cat.setTextSize(14);
        cat.setPadding(0, 0, 0, pad / 2);
        box.addView(cat);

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
        TextView copying = note.apply("");
        copying.setVisibility(android.view.View.GONE);

        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        final EditText handleF = handle;
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(R.string.up_form_title)
                .setView(sv)
                .setPositiveButton(R.string.up_send, null)
                .setNegativeButton(R.string.up_cancel, null)
                .create();
        d.setOnDismissListener(x -> {                     // a copy no upload took over is not kept
            src.closed.set(true);
            synchronized (src) { if (src.uri != null && src.file != null && !src.handedOver) { src.file.delete(); src.file = null; } }
        });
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
                        File file = prepare(a, src, copying);
                        if (file == null) return;                        // closed while copying
                        JSONObject body = new JSONObject()
                                .put("sizeBytes", file.length())
                                .put("durationSec", Math.max(1, src.durationMs / 1000.0))
                                .put("fileName", src.name)
                                .put("title", title.getText().toString().trim())
                                .put("visibility", keys[vis.getCheckedRadioButtonId() - 1000])
                                .put("peopleOnCamera", peopleN)
                                .put("category", src.category)
                                .put("consent", c);
                        if (TempoCategory.CHALK_CAGE.equals(src.category)) body.put("overlay", "cage");
                        if (h != null && !h.isEmpty()) body.put("handle", h);
                        JSONObject r = acct.startUpload(body);
                        boolean gone;
                        synchronized (src) {                              // the dismiss listener deletes a copy nobody took
                            gone = src.closed.get() && src.uri != null;
                            if (!gone) {
                                UploadService.start(a, r.getString("id"), r.getString("uploadUrl"), file, title.getText().toString().trim(),
                                        UploadService.TARGET_SHARE, body.optString("visibility", null), src.category);
                                src.handedOver = true;
                            }
                        }
                        if (gone) { try { acct.deleteVideo(r.getString("id")); } catch (Account.ApiError ignored) {} return; }
                        a.runOnUiThread(() -> { Toast.makeText(a, R.string.up_started, Toast.LENGTH_LONG).show(); d.dismiss(); });
                    } catch (Account.ApiError e) {
                        String msg = AccountActivity.errorText(a, e);
                        a.runOnUiThread(() -> { Toast.makeText(a, msg, Toast.LENGTH_LONG).show(); send.setEnabled(true); });
                    } catch (NoSpace e) {
                        a.runOnUiThread(() -> { Toast.makeText(a, R.string.up_err_space, Toast.LENGTH_LONG).show(); copying.setVisibility(android.view.View.GONE); send.setEnabled(true); });
                    } catch (IOException e) {
                        a.runOnUiThread(() -> { Toast.makeText(a, R.string.upl_unreadable, Toast.LENGTH_LONG).show(); copying.setVisibility(android.view.View.GONE); send.setEnabled(true); });
                    } catch (Exception e) {
                        a.runOnUiThread(() -> { Toast.makeText(a, R.string.acct_err_generic, Toast.LENGTH_LONG).show(); send.setEnabled(true); });
                    }
                }).start();
            });
        });
        d.show();
    }

    private static final class NoSpace extends IOException {}

    /**
     * The file to upload. A picked video is copied into files/picked first, with its progress in the
     * form: the tus upload then reads a file that stays put, so it resumes after the app or phone
     * restarts, which a picker address does not promise. Null when the form was closed meanwhile.
     */
    private static File prepare(Activity a, Source src, TextView progress) throws IOException {
        synchronized (src) { if (src.uri == null || src.file != null) return src.file; }
        File dir = new File(a.getFilesDir(), UploadService.PICKED_DIR);
        dir.mkdirs();
        if (src.size > 0 && dir.getUsableSpace() < src.size + 50L * 1024 * 1024) throw new NoSpace();
        String ext = src.name != null && src.name.lastIndexOf('.') > 0 ? src.name.substring(src.name.lastIndexOf('.')).toLowerCase(java.util.Locale.ROOT) : ".mp4";
        if (!ext.matches("\\.[a-z0-9]{1,5}")) ext = ".mp4";
        File out = new File(dir, java.util.UUID.randomUUID() + ext);
        a.runOnUiThread(() -> { progress.setText(Lang.str(a, R.string.up_copying, 0)); progress.setVisibility(android.view.View.VISIBLE); });
        try (InputStream in = a.getContentResolver().openInputStream(src.uri); OutputStream o = new FileOutputStream(out)) {
            if (in == null) throw new IOException("no stream");
            byte[] buf = new byte[256 * 1024];
            long done = 0; int lastPct = -1, n;
            while ((n = in.read(buf)) > 0) {
                if (src.closed.get()) { out.delete(); return null; }
                o.write(buf, 0, n);
                done += n;
                int pct = UploadProgress.percent(done, src.size);
                if (pct != lastPct) { lastPct = pct; a.runOnUiThread(() -> progress.setText(Lang.str(a, R.string.up_copying, pct))); }
            }
        } catch (IOException e) { out.delete(); throw e; }
        synchronized (src) {
            if (src.closed.get()) { out.delete(); return null; }
            src.file = out;
        }
        a.runOnUiThread(() -> progress.setVisibility(android.view.View.GONE));
        return out;
    }
}
