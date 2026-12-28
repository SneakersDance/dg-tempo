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
 * Settings → Account: sign up, log in, the public profile, the Terms step, log out. Password reset
 * and account deletion open the website's own pages (accounts.md); the verification email links
 * back into the app (VerifyLink, MainActivity). A successful sign-up or log-in finishes with
 * RESULT_OK, so the member lands back on the tab they came from, already signed in.
 */
public final class AccountActivity extends AppCompatActivity {
    private Account acct;
    private LinearLayout root;
    private boolean signUpMode = false;
    /** The "verify your email" banner is on screen: look again when the member comes back (e.g. from the email). */
    private boolean unverifiedShown = false, resumed = false;
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private int handleGen = 0;                         // drops availability answers for text no longer in the field
    private static java.util.List<String> reserved;    // from /api/v1/features, kept while the app runs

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

    @Override protected void onResume() {
        super.onResume();
        if (resumed && unverifiedShown && acct.signedIn()) render();
        resumed = true;
    }

    @Override protected void onDestroy() { h.removeCallbacksAndMessages(null); super.onDestroy(); }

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
        e.setHint(hint);
        e.setSingleLine(type != (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        e.setInputType(type); // after setSingleLine, which would otherwise replace the password dots with plain text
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
    /** Handles an API error itself (e.g. under the handle field): true when no toast is needed. */
    private interface OnError { boolean handle(Account.ApiError e); }
    private void async(Work work, Runnable after) { async(work, after, null); }
    private void async(Work work, Runnable after, OnError onError) {
        new Thread(() -> {
            String err = null;
            Account.ApiError api = null;
            try { work.run(); }
            catch (Account.ApiError e) { err = errorText(this, e); api = e; }
            catch (Exception e) { err = getString(R.string.acct_err_generic); }
            String msg = err;
            Account.ApiError apiErr = api;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (apiErr != null && onError != null && onError.handle(apiErr)) return;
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
            case "HANDLE_TAKEN": case "HANDLE_FORMAT": case "HANDLE_RESERVED": return c.getString(Handles.messageRes(e.code));
            case "TOKEN_EXPIRED": return c.getString(R.string.acct_verify_expired);
            case "TOKEN_INVALID": return c.getString(R.string.acct_verify_invalid);
            case "TERMS_REQUIRED": return c.getString(R.string.acct_err_terms);
            case "EMAIL_NOT_VERIFIED": return c.getString(R.string.acct_err_verify);
            case "UPLOADS_CLOSED": return c.getString(R.string.up_err_closed);
            case "UPLOADS_BLOCKED": return c.getString(R.string.up_err_blocked);
            case "LIMIT": return c.getString("rate".equals(e.detail("limit")) ? R.string.up_err_rate : R.string.up_err_limit);
            case "CONSENT_REQUIRED": return c.getString(R.string.up_err_consent);
            case "INVALID": return c.getString("handle".equals(e.detail("field")) ? R.string.acct_err_handle_format : R.string.acct_err_invalid);
            case "UNAUTHORIZED": return c.getString(R.string.acct_err_logged_out);
            default: return c.getString(R.string.acct_err_generic);
        }
    }

    private void render() {
        root.removeAllViews();
        unverifiedShown = false;
        handleGen++;
        h.removeCallbacksAndMessages(null);
        text(getString(R.string.acct_title), 22, R.color.text).setTypeface(null, android.graphics.Typeface.BOLD);
        if (acct.signedIn()) renderSignedIn(); else renderSignedOut();
    }

    private void renderSignedOut() {
        text(getString(R.string.acct_intro), 14, R.color.muted);
        EditText name = signUpMode ? field(R.string.acct_name_optional, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME, null) : null;
        EditText email = field(R.string.acct_email, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, null);
        EditText pw = field(R.string.acct_password, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, null);
        pw.setTypeface(android.graphics.Typeface.DEFAULT); // password inputs default to monospace, which clips the hint
        CheckBox adult = signUpMode ? check(getString(R.string.acct_adult)) : null;
        CheckBox terms = signUpMode ? check(androidx.core.text.HtmlCompat.fromHtml(
                getString(R.string.acct_terms, Account.BASE + "/terms"), androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY)) : null;
        button(signUpMode ? R.string.acct_sign_up : R.string.acct_log_in, true, v -> {
            String em = email.getText().toString().trim(), p = pw.getText().toString();
            if (em.isEmpty() || p.isEmpty() || (signUpMode && (!adult.isChecked() || !terms.isChecked()))) {
                Toast.makeText(this, R.string.acct_fill_all, Toast.LENGTH_LONG).show();
                return;
            }
            v.setEnabled(false);
            async(() -> { if (signUpMode) acct.signUp(name.getText().toString().trim(), em, p); else acct.signIn(em, p); }, () -> {
                setResult(RESULT_OK);                              // MainActivity shows the tab the member came from
                finish();
            });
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
        button(R.string.acct_delete, false, v -> openSite("/account"));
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
            unverifiedShown = true;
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
        String current = p == null || p.isNull("handle") ? "" : p.optString("handle");
        EditText handle = field(R.string.acct_handle, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, current);
        TextView handleNote = text("", 13, R.color.danger);
        handleNote.setVisibility(View.GONE);
        LinearLayout chips = new LinearLayout(this);
        chips.setVisibility(View.GONE);
        root.addView(chips);
        watchHandle(handle, handleNote, chips, current);
        EditText bio = field(R.string.acct_bio, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE,
                p == null || p.isNull("bio") ? "" : p.optString("bio"));
        bio.setFilters(new android.text.InputFilter[]{GroupsUi.charLimit(GroupsUi.BIO_MAX)});
        button(R.string.acct_save, true, v -> async(() -> acct.updateProfile(name.getText().toString().trim(),
                handle.getText().toString().trim(), bio.getText().toString().trim()),
                () -> Toast.makeText(this, R.string.acct_saved, Toast.LENGTH_SHORT).show(),
                e -> {
                    int res = Handles.messageRes(e);
                    if (res == 0) return false;
                    showHandleProblem(handle, handleNote, chips, getString(res), Handles.suggestions(e.detail));
                    return true;
                }));
        root = saved;
    }

    // ---------------------------------------------------------------- the handle field

    /** While typing: format and reserved words at once, then (after a pause) whether it is free. */
    private void watchHandle(EditText field, TextView note, LinearLayout chips, String current) {
        loadReserved();
        field.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable e) {
                int gen = ++handleGen;
                h.removeCallbacksAndMessages(null);
                String typed = Handles.normalize(e.toString());
                if (typed.isEmpty() || typed.equals(Handles.normalize(current))) { hideHandleNote(note, chips); return; }
                String problem = Handles.problem(typed, reserved);
                if (problem != null) { showHandleProblem(field, note, chips, getString(Handles.messageRes(problem)), null); return; }
                hideHandleNote(note, chips);
                h.postDelayed(() -> new Thread(() -> {
                    try {
                        JSONObject r = acct.handleAvailability(typed);
                        runOnUiThread(() -> {
                            if (isFinishing() || gen != handleGen) return;
                            if (r.optBoolean("available")) {
                                note.setText(getString(R.string.acct_handle_available, typed));
                                note.setTextColor(ContextCompat.getColor(AccountActivity.this, R.color.muted));
                                note.setVisibility(View.VISIBLE);
                                chips.setVisibility(View.GONE);
                                return;
                            }
                            int res = Handles.messageRes(r.isNull("problem") ? Handles.TAKEN : r.optString("problem"));
                            showHandleProblem(field, note, chips, getString(res == 0 ? R.string.acct_err_handle_taken : res), Handles.suggestions(r));
                        });
                    } catch (Account.ApiError ignored) {}          // offline or an older server: the save tells
                }, "handle-check").start(), 500);
            }
        });
    }

    private void hideHandleNote(TextView note, LinearLayout chips) {
        note.setVisibility(View.GONE);
        chips.setVisibility(View.GONE);
    }

    /** Under the handle field (not a toast), with free handles to tap. */
    private void showHandleProblem(EditText field, TextView note, LinearLayout chips, String msg, java.util.List<String> suggestions) {
        note.setText(msg);
        note.setTextColor(ContextCompat.getColor(this, R.color.danger));
        note.setVisibility(View.VISIBLE);
        chips.removeAllViews();
        if (suggestions != null) for (String s : suggestions) {
            Button b = new Button(this, null, 0, R.style.BtnGhost);
            b.setText("@" + s); b.setAllCaps(false); b.setTextSize(13);
            b.setMinWidth(0); b.setMinimumWidth(0);
            b.setPadding(dp(12), 0, dp(12), 0);
            b.setOnClickListener(v -> { field.setText(s); field.setSelection(s.length()); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
            lp.setMarginEnd(dp(6));
            chips.addView(b, lp);
        }
        chips.setVisibility(chips.getChildCount() > 0 ? View.VISIBLE : View.GONE);
    }

    /** The reserved handles, once per run (without them the server still says so on save). */
    private void loadReserved() {
        if (reserved != null) return;
        reserved = new java.util.ArrayList<>();
        new Thread(() -> {
            try { reserved = Handles.reserved(acct.features()); }
            catch (Account.ApiError e) { reserved = null; }
        }, "features").start();
    }
}
