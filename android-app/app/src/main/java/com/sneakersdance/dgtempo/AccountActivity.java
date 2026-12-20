package com.sneakersdance.dgtempo;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.LinkMovementMethod;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

/**
 * Settings → Account: sign up, log in, the public profile, the Terms step, log out, delete the
 * account (AccountDeleteActivity). Password reset and email verification open the website's own
 * pages (accounts.md).
 */
public final class AccountActivity extends AppCompatActivity {
    private Account acct;
    private LinearLayout root;
    private boolean signUpMode = false;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        acct = new Account(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(ContextCompat.getColor(this, R.color.bg));
        sv.setFitsSystemWindows(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        sv.addView(root);
        setContentView(sv);
        render();
    }

    /** Back from Delete account: signed out there, so show the signed-out form. */
    @Override protected void onRestart() {
        super.onRestart();
        boolean was = acct.signedIn();
        acct = new Account(this);
        if (was != acct.signedIn()) render();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(CharSequence s, int sizeSp, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sizeSp); t.setTextColor(ContextCompat.getColor(this, color));
        t.setPadding(0, dp(6), 0, dp(6));
        root.addView(t);
        return t;
    }

    private EditText field(int hint, int type, String value) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setInputType(type); e.setSingleLine(type != (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        e.setTextColor(ContextCompat.getColor(this, R.color.text)); e.setHintTextColor(ContextCompat.getColor(this, R.color.dim));
        if (value != null) e.setText(value);
        root.addView(e);
        return e;
    }

    private CheckBox check(CharSequence label) {
        CheckBox c = new CheckBox(this);
        c.setText(label); c.setTextColor(ContextCompat.getColor(this, R.color.text));
        c.setMovementMethod(LinkMovementMethod.getInstance());
        root.addView(c);
        return c;
    }

    private Button button(int label, boolean accent, View.OnClickListener l) {
        Button btn = new Button(this, null, 0, accent ? R.style.BtnAccent : R.style.BtnGhost);
        btn.setText(label); btn.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        lp.topMargin = dp(8);
        btn.setOnClickListener(l);
        root.addView(btn, lp);
        return btn;
    }

    private void openSite(String path) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Account.BASE + path))); }
        catch (Exception e) { Toast.makeText(this, Account.BASE + path, Toast.LENGTH_LONG).show(); }
    }

    /** Runs `work` off the main thread, then `after` on it if it worked; API errors become a toast in the player's language. */
    private interface Work { void run() throws Exception; }
    private void async(Work work, Runnable after) {
        new Thread(() -> {
            String err = null;
            try { work.run(); }
            catch (Account.ApiError e) { err = errorText(this, e); }
            catch (Exception e) { err = getString(R.string.acct_err_generic); }
            String msg = err;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (msg != null) {
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                    if (!acct.signedIn()) render();                    // re-enable the form, or show logged out
                } else if (after != null) after.run();
            });
        }).start();
    }

    static String errorText(android.content.Context c, Account.ApiError e) {
        switch (e.code) {
            case "NETWORK": return c.getString(R.string.acct_err_network);
            case "INVALID_EMAIL_OR_PASSWORD": return c.getString(R.string.acct_err_login);
            case "USER_ALREADY_EXISTS": case "USER_ALREADY_EXISTS_USE_ANOTHER_EMAIL": return c.getString(R.string.acct_err_exists);
            case "PASSWORD_TOO_SHORT": return c.getString(R.string.acct_err_password);
            case "HANDLE_TAKEN": return c.getString(R.string.acct_err_handle_taken);
            case "TERMS_REQUIRED": return c.getString(R.string.acct_err_terms);
            case "EMAIL_NOT_VERIFIED": return c.getString(R.string.acct_err_verify);
            case "UPLOADS_CLOSED": return c.getString(R.string.up_err_closed);
            case "UPLOADS_BLOCKED": return c.getString(R.string.up_err_blocked);
            case "LIMIT": return c.getString(R.string.up_err_limit);
            case "CONSENT_REQUIRED": return c.getString(R.string.up_err_consent);
            case "INVALID": return c.getString(R.string.acct_err_invalid);
            case "UNAUTHORIZED": return c.getString(R.string.acct_err_logged_out);
            default: return c.getString(R.string.acct_err_generic);
        }
    }

    private void render() {
        root.removeAllViews();
        text(getString(R.string.acct_title), 22, R.color.text).setTypeface(null, android.graphics.Typeface.BOLD);
        if (acct.signedIn()) renderSignedIn(); else renderSignedOut();
    }

    private void renderSignedOut() {
        text(getString(R.string.acct_intro), 14, R.color.muted);
        EditText name = signUpMode ? field(R.string.acct_name, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME, null) : null;
        EditText email = field(R.string.acct_email, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, null);
        EditText pw = field(R.string.acct_password, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, null);
        pw.setTypeface(android.graphics.Typeface.DEFAULT); // password inputs default to monospace, which clips the hint
        CheckBox adult = signUpMode ? check(getString(R.string.acct_adult)) : null;
        CheckBox terms = signUpMode ? check(androidx.core.text.HtmlCompat.fromHtml(
                getString(R.string.acct_terms, Account.BASE + "/terms"), androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY)) : null;
        button(signUpMode ? R.string.acct_sign_up : R.string.acct_log_in, true, v -> {
            String em = email.getText().toString().trim(), p = pw.getText().toString();
            if (em.isEmpty() || p.isEmpty() || (signUpMode && (name.getText().toString().trim().length() < 2 || !adult.isChecked() || !terms.isChecked()))) {
                Toast.makeText(this, R.string.acct_fill_all, Toast.LENGTH_LONG).show();
                return;
            }
            v.setEnabled(false);
            async(() -> { if (signUpMode) acct.signUp(name.getText().toString().trim(), em, p); else acct.signIn(em, p); }, this::render);
        });
        button(signUpMode ? R.string.acct_have_account : R.string.acct_need_account, false, v -> { signUpMode = !signUpMode; render(); });
        button(R.string.acct_forgot, false, v -> openSite("/forgot-password"));
    }

    private void renderSignedIn() {
        TextView status = text("…", 14, R.color.muted);
        async(() -> {
            JSONObject me = acct.me();
            runOnUiThread(() -> showProfile(status, me));
        }, null);
        button(R.string.acct_shared_site, false, v -> openSite("/tempo"));
        button(R.string.acct_log_out, false, v -> async(acct::signOut, this::render));
        button(R.string.del_row, false, v -> startActivity(new Intent(this, AccountDeleteActivity.class)))
                .setTextColor(ContextCompat.getColor(this, R.color.danger));
    }

    private void showProfile(TextView status, JSONObject me) {
        if (isFinishing()) return;
        JSONObject p = me.optJSONObject("profile");
        String email = me.optString("email");
        status.setText(getString(R.string.acct_signed_in_as, email));
        int at = root.indexOfChild(status) + 1;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        root.addView(box, at);
        LinearLayout saved = root;
        root = box;
        if (!me.optBoolean("emailVerified")) {
            text(getString(R.string.acct_unverified), 14, R.color.danger);
            button(R.string.acct_resend, false, v -> async(() -> acct.resendVerification(email),
                    () -> Toast.makeText(this, R.string.acct_resent, Toast.LENGTH_LONG).show()));
        }
        if (!me.optBoolean("termsCurrentForUploads")) {
            text(androidx.core.text.HtmlCompat.fromHtml(getString(R.string.acct_terms_updated, Account.BASE + "/terms"),
                    androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY), 14, R.color.text).setMovementMethod(LinkMovementMethod.getInstance());
            button(R.string.acct_accept_terms, true, v -> async(acct::acceptTerms, this::render));
        }
        text(getString(R.string.acct_profile), 16, R.color.text);
        EditText name = field(R.string.acct_name, InputType.TYPE_CLASS_TEXT, p == null ? "" : p.optString("name"));
        EditText handle = field(R.string.acct_handle, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI,
                p == null || p.isNull("handle") ? "" : p.optString("handle"));
        EditText bio = field(R.string.acct_bio, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE,
                p == null || p.isNull("bio") ? "" : p.optString("bio"));
        button(R.string.acct_save, true, v -> async(() -> acct.updateProfile(name.getText().toString().trim(),
                handle.getText().toString().trim(), bio.getText().toString().trim()),
                () -> Toast.makeText(this, R.string.acct_saved, Toast.LENGTH_SHORT).show()));
        root = saved;
    }
}
