package com.sneakersdance.dgtempo;

import android.Manifest;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.ActivityResultRegistry;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContract;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Pictures and a video for one post, listing, message or group cover (docs/groups/app.md, "Uploading
 * media from the app"; safety.md, "Media consent"). Pictures come from the Photo Picker or the
 * camera, are downscaled to at most 2048 px and sent to a one-time Cloudflare Images address. A video
 * comes from the gallery or a DG Tempo recording and goes through UploadService (tus, resumable, in
 * the background), so the post can be sent while it is still uploading. Before the first upload the
 * binding statements are ticked: once per post or cover, once per conversation.
 */
final class GroupsMediaPicker implements UploadService.Listener {
    static final int PREPARING = 0, UPLOADING = 1, DONE = 2, FAILED = 3;
    private static final int MAX_PX = 2048, JPEG_QUALITY = 85;

    static final class Item {
        final boolean video;
        Uri uri; File file; Bitmap thumb;
        String mediaId, error;
        int state = PREPARING, pct;
        Item(boolean video) { this.video = video; }
    }

    private final GroupsScreen s;
    private final GroupsUi ui;
    private final Activity a;
    /** post, message or cover. */
    private final String context;
    /** The preselected people choice ("none" for listings), or null to make the member choose. */
    private final String people;
    private final String conversationId;
    /** Shown on the upload notification. */
    private final String label;
    private final boolean cover;
    /** Messages: the server says I already ticked the statements in this conversation. */
    boolean conversationConsented;
    /** Messages: the server's id for that consent (ticked on any device). */
    String conversationConsentId;
    private String consentId;
    /** At most this many pictures (10 on posts, 9 on moments). */
    int maxImages = GroupsApi.MAX_IMAGES;

    private int picturesLeft() { return videos() > 0 ? 0 : Math.max(0, maxImages - images()); }

    /** The statements ticked for these uploads (sent with a moment), or null. */
    String consentId() { return consentId; }
    final List<Item> items = new ArrayList<>();
    private LinearLayout root, strip;
    private TextView status;
    private Button[] adds;
    private boolean listening = false, released = false;
    /** Group chat: the post statements ticked once stay for this chat screen (the server takes them for a day). */
    boolean keepConsent;
    /** Called when the list or a state changes (e.g. to enable Send). */
    Runnable onChange;
    /** Cover mode: the picture is uploaded and can be set. */
    Consumer<String> onCoverReady;

    private static final ExecutorService work = Executors.newSingleThreadExecutor();
    private static int seq = 0;

    GroupsMediaPicker(GroupsScreen s, String context, String people, String conversationId, String label) {
        this.s = s; ui = s.ui; a = s.a;
        this.context = context; this.people = people; this.conversationId = conversationId; this.label = label;
        cover = "cover".equals(context);
    }

    // ---------------------------------------------------------------- the view

    View view() {
        root = ui.vertical();
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        strip = new LinearLayout(a);
        hs.addView(strip);
        root.addView(hs);
        LinearLayout row = ui.buttons(root);
        List<Button> bs = new ArrayList<>();
        bs.add(ui.button(row, cover ? R.string.cm_cover_choose : R.string.cm_pictures, false, v -> pickPictures()));
        bs.add(ui.button(row, R.string.cm_camera, false, v -> takePicture()));
        if (!cover) {
            bs.add(ui.button(row, R.string.cm_video, false, v -> pickVideo()));
            bs.add(ui.button(row, R.string.cm_recording, false, v -> pickRecording()));
        }
        adds = bs.toArray(new Button[0]);
        status = ui.text(root, "", 12, ui.cMuted);
        status.setVisibility(View.GONE);
        refresh();
        return root;
    }

    /** Media already on the post being edited: the limits are for the post as a whole. */
    private int onPostImages = 0, onPostVideos = 0;

    /** Editing a published post: count what it already has. */
    GroupsMediaPicker alreadyOnPost(List<GroupsApi.Media> media) {
        onPostImages = 0; onPostVideos = 0;
        if (media != null) for (GroupsApi.Media m : media) { if (m.video()) onPostVideos++; else onPostImages++; }
        return this;
    }

    private int images() { int n = onPostImages; for (Item i : items) if (!i.video) n++; return n; }
    private int videos() { int n = onPostVideos; for (Item i : items) if (i.video) n++; return n; }

    private void refresh() {
        if (released || root == null) return;
        strip.removeAllViews();
        for (Item it : items) strip.addView(tile(it));
        int left = cover ? (items.isEmpty() ? 1 : 0) : picturesLeft();
        boolean video = !cover && GroupsApi.videoFits(images(), videos());
        if (adds != null) {
            adds[0].setEnabled(left > 0); adds[1].setEnabled(left > 0);
            if (adds.length > 2) { adds[2].setEnabled(video); adds[3].setEnabled(video); }
        }
        String st = null;
        for (Item it : items) if (it.state == FAILED && it.error != null) st = it.error;
        if (st == null) for (Item it : items) if (it.video && it.state == UPLOADING) st = a.getString(R.string.cm_video_background);
        status.setText(st == null ? "" : st);
        status.setVisibility(st == null ? View.GONE : View.VISIBLE);
        status.setTextColor(st != null && failed() ? ui.cDanger : ui.cMuted);
        if (onChange != null) onChange.run();
    }

    private View tile(Item it) {
        FrameLayout f = new FrameLayout(a);
        f.setBackground(GroupsMedia.outline(ui, it.state == FAILED ? ui.cDanger : ui.cDim));
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setImageBitmap(it.thumb);
        f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        TextView over = new TextView(a);
        over.setGravity(Gravity.CENTER);
        over.setTextColor(Color.WHITE); over.setTextSize(12);
        over.setShadowLayer(4, 0, 0, Color.BLACK);
        String t;
        switch (it.state) {
            case PREPARING: t = a.getString(R.string.cm_preparing); break;
            case UPLOADING: t = it.pct + "%"; break;
            case FAILED: t = "!"; over.setTextSize(24); break;
            default: t = it.video ? "▶" : "";
        }
        over.setText(t);
        f.addView(over, new FrameLayout.LayoutParams(-1, -1));
        ImageButton x = new ImageButton(a);
        x.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);
        x.setBackgroundColor(0x88000000);
        x.setColorFilter(Color.WHITE);
        x.setPadding(0, 0, 0, 0);
        x.setScaleType(ImageView.ScaleType.FIT_CENTER);
        x.setContentDescription(a.getString(R.string.cm_remove));
        x.setOnClickListener(v -> remove(it));
        f.addView(x, new FrameLayout.LayoutParams(ui.dp(26), ui.dp(26), Gravity.TOP | Gravity.END));
        if (it.state == FAILED && it.error != null) f.setOnClickListener(v -> ui.toast(it.error));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(76), ui.dp(76));
        lp.setMarginEnd(ui.dp(6)); lp.topMargin = ui.dp(6);
        f.setLayoutParams(lp);
        return f;
    }

    private void remove(Item it) {
        items.remove(it);
        if (it.video && it.mediaId != null && it.state == UPLOADING) UploadService.cancel(a, it.mediaId);
        else if (it.video && it.file != null && isCopy(it.file) && it.state != UPLOADING) it.file.delete();
        refresh();
    }

    // ---------------------------------------------------------------- what the composer reads

    /** The uploads to attach, in order: finished pictures, and the video once its upload started. */
    List<String> mediaIds() {
        List<String> out = new ArrayList<>();
        for (Item it : items) if (it.mediaId != null && (it.state == DONE || (it.video && it.state == UPLOADING))) out.add(it.mediaId);
        return out;
    }

    /** A picture still uploading, or a video being prepared: wait before sending. */
    boolean busy() {
        for (Item it : items) if (it.state == PREPARING || (!it.video && it.state == UPLOADING)) return true;
        return false;
    }

    boolean failed() { for (Item it : items) if (it.state == FAILED) return true; return false; }

    boolean isEmpty() { return items.isEmpty(); }

    /** Why the composer may not send yet, or 0. */
    int blocker() {
        if (busy()) return R.string.cm_wait;
        if (failed()) return R.string.cm_err_failed;
        return 0;
    }

    /** Sent: the uploads now belong to the post or message; the video keeps uploading. */
    void sent() {
        items.clear();
        if (!"message".equals(context) && !keepConsent) consentId = null;   // a new post asks again; a conversation or chat keeps its consent
        refresh();
    }

    /** The screen closed: a video that was never attached stops uploading. */
    void release() {
        released = true;
        if (listening) { UploadService.unlisten(this); listening = false; }
        for (Item it : items) {
            if (it.video && it.mediaId != null && it.state == UPLOADING) UploadService.cancel(a, it.mediaId);
            else if (it.video && it.file != null && isCopy(it.file)) it.file.delete();
        }
        items.clear();
    }

    /**
     * Runs a save that attaches media; MEDIA_NOT_READY (the picture's bytes haven't reached Cloudflare
     * yet) is tried again a few times before it counts as an error.
     */
    static <T> GroupsScreen.Work<T> retrying(GroupsScreen.Work<T> w) {
        return () -> {
            for (int i = 0; ; i++) {
                try { return w.run(); }
                catch (Account.ApiError e) {
                    if (!"MEDIA_NOT_READY".equals(e.code) || i >= 5) throw e;
                    try { Thread.sleep(1500L * (i + 1)); } catch (InterruptedException ie) { throw e; }
                }
            }
        };
    }

    // ---------------------------------------------------------------- picking

    private <I, O> void launch(ActivityResultContract<I, O> contract, I input, Consumer<O> got) {
        if (!(a instanceof ComponentActivity)) return;
        ActivityResultRegistry reg = ((ComponentActivity) a).getActivityResultRegistry();
        @SuppressWarnings("unchecked") ActivityResultLauncher<I>[] h = new ActivityResultLauncher[1];
        h[0] = reg.register("community_media_" + (seq++), contract, r -> {
            h[0].unregister();
            if (!released && s.alive) got.accept(r);
        });
        try { h[0].launch(input); }
        catch (android.content.ActivityNotFoundException e) { h[0].unregister(); ui.toast(R.string.cm_err_file); }
    }

    private void pickPictures() {
        int left = cover ? 1 : picturesLeft();
        if (left <= 0) { ui.toast(R.string.cm_err_count); return; }
        PickVisualMediaRequest req = new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build();
        if (left == 1) launch(new ActivityResultContracts.PickVisualMedia(), req, uri -> { if (uri != null) addPictures(Arrays.asList(uri)); });
        else launch(new ActivityResultContracts.PickMultipleVisualMedia(left), req, this::addPictures);
    }

    private void takePicture() {
        if (cover ? !items.isEmpty() : picturesLeft() <= 0) { ui.toast(R.string.cm_err_count); return; }
        // The app declares CAMERA (Chalk Cage), so the camera app may only be asked once it is granted.
        if (ContextCompat.checkSelfPermission(a, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            launch(new ActivityResultContracts.RequestPermission(), Manifest.permission.CAMERA, ok -> {
                if (Boolean.TRUE.equals(ok)) takePicture(); else ui.toast(R.string.cm_camera_denied);
            });
            return;
        }
        File dir = new File(a.getCacheDir(), "camera");
        dir.mkdirs();
        File f = new File(dir, "photo-" + System.currentTimeMillis() + ".jpg");
        Uri uri = FileProvider.getUriForFile(a, a.getPackageName() + ".files", f);
        launch(new ActivityResultContracts.TakePicture(), uri, ok -> {
            if (Boolean.TRUE.equals(ok) && f.length() > 0) addPictures(Arrays.asList(uri));
            else f.delete();
        });
    }

    private void pickVideo() {
        if (!GroupsApi.videoFits(images(), videos())) { ui.toast(R.string.cm_err_count); return; }
        PickVisualMediaRequest req = new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.VideoOnly.INSTANCE).build();
        launch(new ActivityResultContracts.PickVisualMedia(), req, uri -> {
            if (uri == null) return;
            Item it = new Item(true);
            it.uri = uri;
            addVideo(it);
        });
    }

    /** DG Tempo's own recordings (files/recordings, kept 7 days), newest first. */
    private void pickRecording() {
        if (!GroupsApi.videoFits(images(), videos())) { ui.toast(R.string.cm_err_count); return; }
        File[] fs = new File(a.getFilesDir(), "recordings").listFiles(f -> f.getName().endsWith(".mp4"));
        if (fs == null || fs.length == 0) { ui.toast(R.string.cm_no_recordings); return; }
        Arrays.sort(fs, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
        String[] names = new String[fs.length];
        for (int i = 0; i < fs.length; i++)
            names[i] = DateUtils.formatDateTime(a, fs[i].lastModified(), DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_MONTH);
        ui.pick(a.getString(R.string.cm_pick_recording), names, w -> {
            Item it = new Item(true);
            it.file = fs[w];
            addVideo(it);
        });
    }

    private void addPictures(List<Uri> uris) {
        if (uris == null || uris.isEmpty()) return;
        int left = cover ? (items.isEmpty() ? 1 : 0) : picturesLeft();
        if (uris.size() > left) { ui.toast(R.string.cm_err_count); uris = uris.subList(0, left); }
        if (uris.isEmpty()) return;
        final List<Uri> chosen = new ArrayList<>(uris);
        withConsent(() -> {
            for (Uri u : chosen) {
                Item it = new Item(false);
                it.uri = u;
                items.add(it);
                uploadPicture(it);
            }
            refresh();
        });
    }

    private void addVideo(Item it) {
        withConsent(() -> {
            if (!GroupsApi.videoFits(images(), videos())) { ui.toast(R.string.cm_err_count); return; }
            items.add(it);
            refresh();
            uploadVideo(it);
        });
    }

    // ---------------------------------------------------------------- consent

    private SharedPreferences prefs() { return a.getSharedPreferences("community_media", Activity.MODE_PRIVATE); }

    /**
     * The statements before the first upload. A conversation's consent lasts as long as the
     * conversation: the id is kept on the phone, and the statements are skipped when the server says
     * they were ticked (otherwise, e.g. ticked on the website, they are shown again).
     */
    private void withConsent(Runnable go) {
        if (consentId == null && "message".equals(context) && conversationConsented) {
            consentId = conversationConsentId != null ? conversationConsentId : prefs().getString("conv:" + conversationId, null);
        }
        if (consentId != null) { go.run(); return; }
        s.run(() -> s.api.consentText(context, "adults"), text -> askConsent(text, go));
    }

    private void askConsent(GroupsApi.ConsentText text, Runnable go) {
        ScrollView[] h = new ScrollView[1];
        LinearLayout body = ui.dialogBody(h);
        ui.muted(body, a.getString(R.string.up_binding_note));
        CheckBox own = ui.check(body, text.text("ownership"));
        CheckBox dist = ui.check(body, text.text("distribution"));
        own.setTextSize(13); dist.setTextSize(13);
        own.setTextDirection(View.TEXT_DIRECTION_LTR); dist.setTextDirection(View.TEXT_DIRECTION_LTR);
        ui.section(body, a.getString(R.string.cm_people));
        RadioGroup rg = new RadioGroup(a);
        List<String> ids = new ArrayList<>();
        for (String[] pc : text.peopleChoices) {
            RadioButton r = new RadioButton(a);
            r.setId(View.generateViewId());
            r.setText(pc[1]); r.setTextColor(ui.cText); r.setTextSize(13);
            r.setTextDirection(View.TEXT_DIRECTION_LTR);
            r.setTag(pc[0]);
            rg.addView(r);
            ids.add(pc[0]);
            if (pc[0].equals(people)) r.setChecked(true);
        }
        body.addView(rg);
        AlertDialog d = new AlertDialog.Builder(a).setTitle(R.string.cm_consent_title).setView(h[0])
                .setPositiveButton(R.string.cm_upload, null).setNegativeButton(R.string.up_cancel, null).create();
        d.setOnShowListener(x -> {
            Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE);
            Runnable gate = () -> ok.setEnabled(own.isChecked() && dist.isChecked() && rg.getCheckedRadioButtonId() != -1);
            own.setOnCheckedChangeListener((c, on) -> gate.run());
            dist.setOnCheckedChangeListener((c, on) -> gate.run());
            rg.setOnCheckedChangeListener((g, id) -> gate.run());
            gate.run();
            ok.setOnClickListener(v -> {
                View chosen = rg.findViewById(rg.getCheckedRadioButtonId());
                String who = chosen == null ? null : (String) chosen.getTag();
                if (who == null) return;
                ok.setEnabled(false);
                s.run(() -> s.api.giveConsent(text.version, context, who, "message".equals(context) ? conversationId : null), c -> {
                    d.dismiss();
                    consentId = c.consentId;
                    if ("message".equals(context) && consentId != null) {
                        prefs().edit().putString("conv:" + conversationId, consentId).apply();
                        conversationConsented = true;
                    }
                    if (consentId != null) go.run();
                }, e -> { ok.setEnabled(true); ui.toast(ui.error(e)); });
            });
        });
        d.show();
    }

    /** The server no longer takes this consent: ask again next time. */
    private void forgetConsent() {
        consentId = null;
        if ("message".equals(context)) prefs().edit().remove("conv:" + conversationId).apply();
    }

    // ---------------------------------------------------------------- uploading

    private void later(Runnable r) { a.runOnUiThread(() -> { if (!released && s.alive && !a.isDestroyed()) r.run(); }); }

    private void fail(Item it, String why) {
        later(() -> { it.state = FAILED; it.error = why; refresh(); });
    }

    private void fail(Item it, Account.ApiError e) {
        if ("CONSENT_REQUIRED".equals(e.code)) later(this::forgetConsent);
        fail(it, ui.error(e));
    }

    private void uploadPicture(Item it) {
        final String consent = consentId;
        final ContentResolver cr = a.getContentResolver();
        work.execute(() -> {
            try {
                Bitmap full = decode(cr, it.uri, MAX_PX);
                if (full == null) throw new IOException("undecodable");
                Bitmap small = Bitmap.createScaledBitmap(full, Math.max(1, full.getWidth() * ui.dp(76) / Math.max(full.getWidth(), full.getHeight())),
                        Math.max(1, full.getHeight() * ui.dp(76) / Math.max(full.getWidth(), full.getHeight())), true);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                full.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out);
                if (small != full) full.recycle();
                byte[] jpeg = out.toByteArray();
                later(() -> { it.thumb = small; it.state = UPLOADING; it.pct = 0; refresh(); });
                GroupsApi.Upload u = s.api.imageUpload(consent);
                if (u.mediaId == null || u.uploadUrl == null) throw new Account.ApiError(0, "UPSTREAM", "");
                it.mediaId = u.mediaId;
                long[] shown = {0};
                GroupsApi.postImage(u.uploadUrl, jpeg, (sent, total) -> {
                    int p = UploadProgress.percent(sent, total);
                    if (p - shown[0] >= 5) { shown[0] = p; later(() -> { it.pct = p; refresh(); }); }
                });
                later(() -> { it.state = DONE; it.pct = 100; refresh(); if (cover && onCoverReady != null) onCoverReady.accept(it.mediaId); });
            } catch (Account.ApiError e) {
                fail(it, e);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                fail(it, a.getString(R.string.cm_err_file));
            }
        });
    }

    private void uploadVideo(Item it) {
        final String consent = consentId;
        final Activity act = a;
        work.execute(() -> {
            File copy = null;
            try {
                long size;
                long ms = 0;
                Bitmap frame = null;
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                try {
                    if (it.file != null) r.setDataSource(it.file.getAbsolutePath()); else r.setDataSource(act, it.uri);
                    String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    ms = d == null ? 0 : Long.parseLong(d);
                    if (Build.VERSION.SDK_INT >= 27) frame = r.getScaledFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, ui.dp(76), ui.dp(76));
                    else {
                        Bitmap big = r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                        if (big != null) {
                            int[] wh = GroupsApi.scaledSize(big.getWidth(), big.getHeight(), ui.dp(76));
                            frame = Bitmap.createScaledBitmap(big, wh[0], wh[1], true);
                        }
                    }
                } catch (Exception ignored) {
                } finally { try { r.release(); } catch (Exception ignored) {} }
                final Bitmap fr = frame;
                later(() -> { it.thumb = fr; refresh(); });
                size = it.file != null ? it.file.length() : size(act.getContentResolver(), it.uri);
                if (GroupsApi.videoTooBig(size, ms / 1000.0) != null) { fail(it, act.getString(R.string.cm_err_big)); return; }
                if (it.file == null) {                      // the tus upload reads a file: copy the picked video
                    File dir = new File(act.getFilesDir(), "community");
                    dir.mkdirs();
                    copy = new File(dir, UUID.randomUUID() + ".mp4");
                    try (InputStream in = act.getContentResolver().openInputStream(it.uri); OutputStream o = new FileOutputStream(copy)) {
                        if (in == null) throw new IOException("no stream");
                        byte[] buf = new byte[256 * 1024];
                        for (int n; (n = in.read(buf)) > 0; ) { if (released) throw new IOException("closed"); o.write(buf, 0, n); }
                    }
                    it.file = copy;
                    size = copy.length();
                }
                GroupsApi.Upload u = s.api.videoUpload(consent, size, Math.max(1, ms / 1000.0), it.file.getName());
                if (u.mediaId == null || u.uploadUrl == null) throw new Account.ApiError(0, "UPSTREAM", "");
                final File f = it.file;
                later(() -> {
                    it.mediaId = u.mediaId; it.state = UPLOADING; it.pct = 0;
                    UploadService.start(act, u.mediaId, u.uploadUrl, f, label == null || label.isEmpty() ? act.getString(R.string.cm_video) : label, UploadService.TARGET_MEDIA);
                    if (!listening) { UploadService.listen(this); listening = true; }
                    refresh();
                });
                if (released && copy != null) copy.delete();           // closed meanwhile: never started; the server purges it
            } catch (Account.ApiError e) {
                if (copy != null) copy.delete();
                fail(it, e);
            } catch (IOException | RuntimeException e) {
                if (copy != null) copy.delete();
                fail(it, act.getString(R.string.cm_err_file));
            }
        });
    }

    @Override public void onUploadsChanged() {
        if (released) return;
        boolean changed = false;
        for (Item it : items) {
            if (!it.video || it.state != UPLOADING || it.mediaId == null) continue;
            UploadService.Job j = UploadService.job(a, it.mediaId);
            if (j != null) {
                if (j.percent() != it.pct) { it.pct = j.percent(); changed = true; }
                continue;
            }
            org.json.JSONObject last = UploadService.last(a);
            if (it.mediaId.equals(last.optString("id")) && UploadProgress.FAILED.equals(last.optString("state"))) {
                it.state = FAILED;
                it.error = last.isNull("error") ? a.getString(R.string.up_failed) : last.optString("error");
            } else { it.state = DONE; it.pct = 100; }
            changed = true;
        }
        if (changed) refresh();
    }

    private static boolean isCopy(File f) { File d = f.getParentFile(); return d != null && "community".equals(d.getName()); }

    private static long size(ContentResolver cr, Uri uri) {
        try (Cursor c = cr.query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } catch (RuntimeException ignored) {}
        return 0;
    }

    /** The picture, upright and no larger than `max` pixels on its long side. */
    static Bitmap decode(ContentResolver cr, Uri uri, int max) throws IOException {
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, uri), (dec, info, src) -> {
                int[] wh = GroupsApi.scaledSize(info.getSize().getWidth(), info.getSize().getHeight(), max);
                dec.setTargetSize(wh[0], wh[1]);
                dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = cr.openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= max) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        Bitmap b;
        try (InputStream in = cr.openInputStream(uri)) { b = BitmapFactory.decodeStream(in, null, d); }
        if (b == null) return null;
        int[] wh = GroupsApi.scaledSize(b.getWidth(), b.getHeight(), max);
        if (wh[0] == b.getWidth()) return b;
        Bitmap s = Bitmap.createScaledBitmap(b, wh[0], wh[1], true);
        b.recycle();
        return s;
    }
}
