package com.sneakersdance.dgtempo;

import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import java.util.Locale;
import java.util.TimeZone;

/**
 * Me → Delete account (website docs/account-deletion.md). What happens, then the password, a
 * confirm box and a red button. Site admins see why they can't. On success: a dialog with the
 * date, and the phone is signed out (the server already ended the session).
 */
public final class AccountDeleteActivity extends AppCompatActivity {
    private Account acct;
    private LinearLayout root, form;
    private TextView status;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        acct = new Account(this);
        if (!acct.signedIn()) { finish(); return; }
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(ContextCompat.getColor(this, R.color.bg));
        sv.setFitsSystemWindows(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        sv.addView(root);
        setContentView(sv);

        text(root, getString(R.string.del_title), 22, R.color.text).setTypeface(null, Typeface.BOLD);
        text(root, getString(R.string.del_intro), 15, R.color.text);
        for (int s : new int[]{R.string.del_p_signout, R.string.del_p_30days, R.string.del_p_erased,
                R.string.del_p_groups, R.string.del_p_payments, R.string.del_p_pass})
            text(root, "•  " + getString(s), 14, R.color.muted).setPadding(dp(8), dp(4), 0, dp(4));
        status = text(root, "…", 14, R.color.muted);
        loadStatus();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(LinearLayout box, CharSequence s, int sizeSp, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sizeSp); t.setTextColor(ContextCompat.getColor(this, color));
        t.setPadding(0, dp(6), 0, dp(6));
        box.addView(t);
        return t;
    }

    /** GET first: a site admin gets the reason instead of the form. If it fails the form shows anyway (POST says FORBIDDEN too). */
    private void loadStatus() {
        new Thread(() -> {
            AccountDeletion.Status s = null;
            Account.ApiError err = null;
            try { s = AccountDeletion.status(acct.deletionStatus()); } catch (Account.ApiError e) { err = e; }
            AccountDeletion.Status st = s;
            Account.ApiError er = err;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (er != null && !acct.signedIn()) { Toast.makeText(this, AccountActivity.errorText(this, er), Toast.LENGTH_LONG).show(); finish(); return; }
                if (st != null && st.admin()) { showAdmin(); return; }
                status.setVisibility(View.GONE);
                showForm();
            });
        }, "deletion-status").start();
    }

    private void showAdmin() {
        if (form != null) form.setVisibility(View.GONE);
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.del_admin);
        status.setTextColor(ContextCompat.getColor(this, R.color.danger));
    }

    private void showForm() {
        form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(0, dp(8), 0, 0);
        root.addView(form);

        EditText pw = new EditText(this);
        pw.setHint(R.string.del_password);
        pw.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pw.setSingleLine(true);
        pw.setTypeface(Typeface.DEFAULT);        // password inputs default to monospace, which clips the hint
        pw.setTextColor(ContextCompat.getColor(this, R.color.text)); pw.setHintTextColor(ContextCompat.getColor(this, R.color.dim));
        form.addView(pw);
        TextView pwError = text(form, getString(R.string.del_wrong_password), 13, R.color.danger);
        pwError.setVisibility(View.GONE);

        CheckBox confirm = new CheckBox(this);
        confirm.setText(R.string.del_confirm);
        confirm.setTextColor(ContextCompat.getColor(this, R.color.text));
        form.addView(confirm);

        Button go = new Button(this, null, 0, R.style.BtnAccent);
        go.setText(R.string.del_button); go.setAllCaps(false);
        go.setBackgroundResource(R.drawable.bg_btn_danger);
        go.setTextColor(ContextCompat.getColor(this, R.color.bg));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        lp.topMargin = dp(12);
        form.addView(go, lp);

        Runnable update = () -> {
            boolean on = AccountDeletion.canSubmit(confirm.isChecked(), pw.getText());
            go.setEnabled(on);
            go.setAlpha(on ? 1f : 0.4f);
        };
        update.run();
        confirm.setOnCheckedChangeListener((c, on) -> update.run());
        pw.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { pwError.setVisibility(View.GONE); update.run(); }
        });

        go.setOnClickListener(v -> {
            if (!AccountDeletion.canSubmit(confirm.isChecked(), pw.getText())) return;
            String password = pw.getText().toString();
            setBusy(true, pw, confirm, go);
            new Thread(() -> {
                String due = null;
                Account.ApiError err = null;
                try { due = acct.requestDeletion(password); } catch (Account.ApiError e) { err = e; }
                String d = due;
                Account.ApiError er = err;
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (er == null) { done(d); return; }
                    setBusy(false, pw, confirm, go);
                    update.run();
                    switch (AccountDeletion.failure(er)) {
                        case WRONG_PASSWORD:
                            pwError.setVisibility(View.VISIBLE);
                            pw.requestFocus();
                            pw.selectAll();
                            break;
                        case ADMIN:
                            showAdmin();
                            break;
                        default:
                            Toast.makeText(this, AccountActivity.errorText(this, er), Toast.LENGTH_LONG).show();
                            if (!acct.signedIn()) finish();          // the session had already ended
                    }
                });
            }, "deletion-request").start();
        });
    }

    private void setBusy(boolean busy, View... views) {
        for (View v : views) v.setEnabled(!busy);
    }

    /** Already signed out on this phone (Account.requestDeletion); the dialog says when, then back to the signed-out app. */
    private void done(String dueIso) {
        String date = AccountDeletion.formatDue(dueIso, Locale.getDefault(), TimeZone.getDefault());
        new AlertDialog.Builder(this)
                .setTitle(R.string.del_done_title)
                .setMessage(date != null ? getString(R.string.del_done, date) : getString(R.string.del_done_nodate))
                .setCancelable(false)
                .setPositiveButton(android.R.string.ok, (dlg, w) -> finish())
                .show();
    }
}
