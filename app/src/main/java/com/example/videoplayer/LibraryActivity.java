package com.example.videoplayer;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ContentUris;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.Size;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Home screen: browse videos by folder or all together, search, sort, open files or links. */
public class LibraryActivity extends Activity {

    private static final int REQ_PERMISSION = 1;
    private static final int REQ_PICK_FILES = 2;

    private static final int SORT_DATE = 0;
    private static final int SORT_NAME = 1;
    private static final int SORT_SIZE = 2;
    private static final int SORT_DURATION = 3;

    static final class Video {
        long id;
        String name;
        long duration;
        long size;
        long added;
        long bucketId;
        String bucket;
        String dir;
        int height;
        Uri uri;
    }

    static final class Row {
        boolean folder;
        String name;
        long bucketId;
        int count;
        long totalDuration;
        int newCount;
        boolean hasLast;
        String parent;
        Video video;
    }

    private final List<Video> all = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private final ExecutorService exec = Executors.newFixedThreadPool(3);
    private final LruCache<Long, Bitmap> thumbs = new LruCache<>(120);

    private ListView list;
    private EditText search;
    private TextView title;
    private View btnBack;
    private View libContent;
    private View emptyBox;
    private TextView emptyText;
    private Button btnGrant;
    private GlassNavBar nav;
    private LiquidGlassView fab;
    private RowAdapter adapter;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean glassPending;
    private boolean ciDone;

    private boolean showFolders = true;
    private long openBucket = Long.MIN_VALUE;
    private String openBucketName = "";
    private String query = "";
    private int sort;
    private boolean permissionAsked;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_library);
        getWindow().setStatusBarColor(0xFF1A1A1D);
        getWindow().setNavigationBarColor(0xFF0E0E10);

        list = findViewById(R.id.list);
        search = findViewById(R.id.search);
        title = findViewById(R.id.title);
        btnBack = findViewById(R.id.btn_back);
        libContent = findViewById(R.id.lib_content);
        emptyBox = findViewById(R.id.empty_box);
        emptyText = findViewById(R.id.empty_text);
        btnGrant = findViewById(R.id.btn_grant);
        nav = findViewById(R.id.nav);
        fab = findViewById(R.id.fab);

        sort = Util.prefs(this).getInt("sort", SORT_DATE);

        adapter = new RowAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> onRowClicked(rows.get(pos)));
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int state) {
                boolean moving = state != SCROLL_STATE_IDLE;
                nav.setLive(moving);
                fab.setLive(moving);
                if (!moving) refreshGlass();
            }

            @Override
            public void onScroll(AbsListView v, int first, int visible, int total) {}
        });

        nav.setSource(libContent);
        fab.setSource(libContent);
        nav.setIcons(R.drawable.ic_home, R.drawable.ic_queue_music,
                R.drawable.ic_account_tree, R.drawable.ic_more_horiz);
        nav.setListener(index -> {
            switch (index) {
                case 0:
                    showFolders = true;
                    openBucket = Long.MIN_VALUE;
                    rebuild();
                    return true;
                case 1:
                    showFolders = false;
                    openBucket = Long.MIN_VALUE;
                    rebuild();
                    return true;
                case 2:
                    pickFiles();
                    return false;
                default:
                    showMoreSheet();
                    return false;
            }
        });
        fab.setOnClickListener(v -> resumeLast());
        Fx.press(fab);

        btnBack.setOnClickListener(v -> onBackPressed());
        findViewById(R.id.btn_search).setOnClickListener(v -> toggleSearch());
        findViewById(R.id.btn_sort).setOnClickListener(v -> showSortDialog());
        findViewById(R.id.btn_settings).setOnClickListener(v -> showSettingsSheet());
        Fx.press(findViewById(R.id.btn_search));
        Fx.press(findViewById(R.id.btn_sort));
        Fx.press(findViewById(R.id.btn_settings));
        Fx.press(btnBack);
        btnGrant.setOnClickListener(v -> requestAccess());

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase(Locale.getDefault());
                rebuild();
            }
        });
        search.setOnEditorActionListener((v, action, e) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard();
                return true;
            }
            return false;
        });

        rebuild();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (hasAccess()) {
            loadVideos();
        } else if (!permissionAsked) {
            permissionAsked = true;
            requestAccess();
        } else {
            rebuild();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        exec.shutdownNow();
    }

    @Override
    public void onBackPressed() {
        if (GlassSheet.dismissCurrent(this)) return;
        if (openBucket != Long.MIN_VALUE) {
            openBucket = Long.MIN_VALUE;
            rebuild();
        } else if (search.getVisibility() == View.VISIBLE && !query.isEmpty()) {
            search.setText("");
        } else {
            super.onBackPressed();
        }
    }

    // ---- permission -------------------------------------------------------

    private String permissionName() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_VIDEO
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private boolean hasAccess() {
        return checkSelfPermission(permissionName()) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestAccess() {
        requestPermissions(new String[]{permissionName()}, REQ_PERMISSION);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_PERMISSION) {
            if (hasAccess()) {
                loadVideos();
            } else {
                rebuild();
            }
        }
    }

    // ---- loading ----------------------------------------------------------

    private void loadVideos() {
        exec.execute(() -> {
            List<Video> found = new ArrayList<>();
            Uri base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            String[] proj = {
                    MediaStore.Video.Media._ID,
                    MediaStore.Video.Media.DISPLAY_NAME,
                    MediaStore.Video.Media.DURATION,
                    MediaStore.Video.Media.SIZE,
                    MediaStore.Video.Media.DATE_ADDED,
                    MediaStore.Video.Media.BUCKET_ID,
                    MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                    Build.VERSION.SDK_INT >= 29
                            ? MediaStore.Video.Media.RELATIVE_PATH
                            : MediaStore.Video.Media.DATA,
                    MediaStore.Video.Media.HEIGHT
            };
            try (Cursor c = getContentResolver().query(base, proj, null, null, null)) {
                if (c != null) {
                    while (c.moveToNext()) {
                        Video v = new Video();
                        v.id = c.getLong(0);
                        v.name = c.getString(1) == null ? "Video " + v.id : c.getString(1);
                        v.duration = c.getLong(2);
                        v.size = c.getLong(3);
                        v.added = c.getLong(4);
                        v.bucketId = c.getLong(5);
                        v.bucket = c.getString(6) == null ? "Unknown" : c.getString(6);
                        v.uri = ContentUris.withAppendedId(base, v.id);
                        v.height = c.getInt(8);
                        String raw = c.getString(7);
                        if (raw == null) raw = "";
                        if (Build.VERSION.SDK_INT >= 29) {
                            String rel = raw.endsWith("/") ? raw.substring(0, raw.length() - 1) : raw;
                            v.dir = "/storage/emulated/0" + (rel.isEmpty() ? "" : "/" + rel);
                        } else {
                            int cut = raw.lastIndexOf('/');
                            v.dir = cut > 0 ? raw.substring(0, cut) : raw;
                        }
                        found.add(v);
                    }
                }
            } catch (Exception ignored) {
            }
            runOnUiThread(() -> {
                all.clear();
                all.addAll(found);
                rebuild();
                applyCi();
            });
        });
    }

    // ---- list building ----------------------------------------------------

    private void rebuild() {
        boolean access = hasAccess();
        rows.clear();

        List<Video> filtered = new ArrayList<>();
        for (Video v : all) {
            if (query.isEmpty() || v.name.toLowerCase(Locale.getDefault()).contains(query)) {
                filtered.add(v);
            }
        }

        boolean insideFolder = openBucket != Long.MIN_VALUE;
        if (insideFolder) {
            List<Video> inFolder = new ArrayList<>();
            for (Video v : filtered) {
                if (v.bucketId == openBucket) inFolder.add(v);
            }
            sortVideos(inFolder);
            for (Video v : inFolder) rows.add(videoRow(v));
        } else if (showFolders && query.isEmpty()) {
            Map<Long, Row> folders = new LinkedHashMap<>();
            String last = Util.lastId(this);
            long weekAgo = System.currentTimeMillis() / 1000 - 7L * 86400;
            for (Video v : filtered) {
                Row r = folders.get(v.bucketId);
                if (r == null) {
                    r = new Row();
                    r.folder = true;
                    r.name = v.bucket;
                    r.bucketId = v.bucketId;
                    int cut = v.dir == null ? -1 : v.dir.lastIndexOf('/');
                    r.parent = cut > 0 ? v.dir.substring(0, cut) : "";
                    folders.put(v.bucketId, r);
                }
                r.count++;
                r.totalDuration += v.duration;
                String id = v.uri.toString();
                if (!Util.isPlayed(this, id) && v.added > weekAgo) r.newCount++;
                if (id.equals(last)) r.hasLast = true;
            }
            List<Row> sorted = new ArrayList<>(folders.values());
            Collections.sort(sorted, (a, b) -> a.name.compareToIgnoreCase(b.name));
            rows.addAll(sorted);
        } else {
            sortVideos(filtered);
            for (Video v : filtered) rows.add(videoRow(v));
        }

        title.setText(insideFolder ? openBucketName : "Video Player");
        btnBack.setVisibility(insideFolder ? View.VISIBLE : View.GONE);
        nav.setSelected(showFolders ? 0 : 1, true);
        updateFab();

        if (rows.isEmpty()) {
            emptyBox.setVisibility(View.VISIBLE);
            if (!access) {
                emptyText.setText("Allow access to see the videos on your phone, "
                        + "or use the folder button to open a file.");
                btnGrant.setVisibility(View.VISIBLE);
            } else {
                emptyText.setText(query.isEmpty() ? "No videos found" : "No matches");
                btnGrant.setVisibility(View.GONE);
            }
        } else {
            emptyBox.setVisibility(View.GONE);
        }
        adapter.notifyDataSetChanged();
        refreshGlass();
    }

    private void updateFab() {
        String last = Util.lastId(this);
        fab.setVisibility(last != null && openBucket == Long.MIN_VALUE ? View.VISIBLE : View.GONE);
    }

    /** Re-records the blurred backdrop of the glass bar and button (they are static unless scrolling). */
    private void refreshGlass() {
        nav.invalidate();
        fab.invalidate();
        if (glassPending) return;
        glassPending = true;
        ui.postDelayed(() -> {
            glassPending = false;
            nav.invalidate();
            fab.invalidate();
        }, 260);
    }

    private void resumeLast() {
        String id = Util.lastId(this);
        if (id == null) return;
        Video hit = null;
        for (Video v : all) {
            if (v.uri.toString().equals(id)) {
                hit = v;
                break;
            }
        }
        if (hit == null) {
            List<String> u = new ArrayList<>();
            List<String> t = new ArrayList<>();
            u.add(id);
            String lt = Util.lastTitle(this);
            t.add(lt == null ? id : lt);
            startPlayer(u, t, 0);
            return;
        }
        List<Video> sameFolder = new ArrayList<>();
        for (Video v : all) {
            if (v.bucketId == hit.bucketId) sameFolder.add(v);
        }
        sortVideos(sameFolder);
        List<String> uris = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        int index = 0;
        for (Video v : sameFolder) {
            if (v == hit) index = uris.size();
            uris.add(v.uri.toString());
            titles.add(v.name);
        }
        startPlayer(uris, titles, index);
    }

    private void applyCi() {
        Intent i = getIntent();
        if (ciDone || i == null) return;
        ciDone = true;
        if ("all".equals(i.getStringExtra("ci_mode"))) {
            showFolders = false;
            rebuild();
        }
        String b = i.getStringExtra("ci_bucket");
        if (b != null) {
            for (Video v : all) {
                if (v.bucket.equals(b)) {
                    openBucket = v.bucketId;
                    openBucketName = v.bucket;
                    rebuild();
                    break;
                }
            }
        }
        String sh = i.getStringExtra("ci_sheet");
        if (sh == null) return;
        switch (sh) {
            case "sort": showSortDialog(); break;
            case "settings": showSettingsSheet(); break;
            case "more": showMoreSheet(); break;
            case "url": showUrlDialog(); break;
            case "subs":
                SubtitleSheet.show(this, SubtitleStyle.load(this), () -> {}, null, null);
                break;
            default: break;
        }
    }

    private void showSettingsSheet() {
        boolean sw = Util.prefs(this).getBoolean("sw", false);
        GlassSheet sheet = new GlassSheet(this, "Settings");
        sheet.action(R.drawable.ic_text_format, "Subtitle style…", () ->
                SubtitleSheet.show(this, SubtitleStyle.load(this), () -> {}, null, null));
        sheet.choice("Hardware decoder", !sw, () ->
                Util.prefs(this).edit().putBoolean("sw", false).apply());
        sheet.choice("Software decoder", sw, () ->
                Util.prefs(this).edit().putBoolean("sw", true).apply());
        sheet.action(R.drawable.ic_refresh, "Clear watch history", () -> {
            Util.clearHistory(this);
            rebuild();
            Toast.makeText(this, "History cleared", Toast.LENGTH_SHORT).show();
        });
        sheet.show();
    }

    private void showMoreSheet() {
        GlassSheet sheet = new GlassSheet(this, "More");
        sheet.action(R.drawable.ic_link, "Open network stream", this::showUrlDialog);
        sheet.action(R.drawable.ic_folder_open, "Open a video file", this::pickFiles);
        sheet.action(R.drawable.ic_sort, "Sort by…", this::showSortDialog);
        sheet.action(R.drawable.ic_refresh, "Refresh library", this::loadVideos);
        sheet.action(R.drawable.ic_settings, "Settings", this::showSettingsSheet);
        sheet.show();
    }

    private Row videoRow(Video v) {
        Row r = new Row();
        r.video = v;
        r.name = v.name;
        return r;
    }

    private void sortVideos(List<Video> vs) {
        switch (sort) {
            case SORT_NAME:
                Collections.sort(vs, (a, b) -> a.name.compareToIgnoreCase(b.name));
                break;
            case SORT_SIZE:
                Collections.sort(vs, (a, b) -> Long.compare(b.size, a.size));
                break;
            case SORT_DURATION:
                Collections.sort(vs, (a, b) -> Long.compare(b.duration, a.duration));
                break;
            default:
                Collections.sort(vs, (a, b) -> Long.compare(b.added, a.added));
        }
    }

    // ---- actions ----------------------------------------------------------

    private void onRowClicked(Row r) {
        if (r.folder) {
            openBucket = r.bucketId;
            openBucketName = r.name;
            rebuild();
            list.setSelection(0);
            return;
        }
        List<String> uris = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        int index = 0;
        for (Row other : rows) {
            if (other.folder) continue;
            if (other == r) index = uris.size();
            uris.add(other.video.uri.toString());
            titles.add(other.video.name);
        }
        startPlayer(uris, titles, index);
    }

    private void startPlayer(List<String> uris, List<String> titles, int index) {
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("uris", uris.toArray(new String[0]));
        i.putExtra("titles", titles.toArray(new String[0]));
        i.putExtra("index", index);
        startActivity(i);
    }

    private void toggleSearch() {
        if (search.getVisibility() == View.VISIBLE) {
            search.setText("");
            search.setVisibility(View.GONE);
            hideKeyboard();
        } else {
            search.setVisibility(View.VISIBLE);
            search.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            imm.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    private void showSortDialog() {
        String[] names = {"Newest first", "Name (A–Z)", "Largest first", "Longest first"};
        GlassSheet sheet = new GlassSheet(this, "Sort by");
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            sheet.choice(names[i], sort == i, () -> {
                sort = idx;
                Util.prefs(this).edit().putInt("sort", sort).apply();
                rebuild();
            });
        }
        sheet.show();
    }

    private void showUrlDialog() {
        GlassSheet sheet = new GlassSheet(this, "Open network stream").withKeyboard();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Util.dp(this, 24), Util.dp(this, 4), Util.dp(this, 24), Util.dp(this, 16));

        EditText input = new EditText(this);
        input.setHint("https://example.com/video.mp4");
        input.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_GO);
        input.setTextColor(0xFFFFFFFF);
        input.setHintTextColor(0xFF80808A);
        input.setBackgroundResource(R.drawable.bg_search);
        input.setPadding(Util.dp(this, 22), 0, Util.dp(this, 22), 0);
        box.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Util.dp(this, 50)));

        TextView play = GlassSheet.chip(this, "Play", true);
        play.setTextSize(16);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Util.dp(this, 48));
        pp.topMargin = Util.dp(this, 14);
        box.addView(play, pp);

        Runnable go = () -> {
            String url = input.getText().toString().trim();
            if (url.isEmpty()) return;
            if (!url.contains("://")) url = "https://" + url;
            sheet.dismiss();
            String last = Uri.parse(url).getLastPathSegment();
            List<String> u = new ArrayList<>();
            List<String> t = new ArrayList<>();
            u.add(url);
            t.add(last == null ? url : last);
            startPlayer(u, t, 0);
        };
        play.setOnClickListener(v -> go.run());
        input.setOnEditorActionListener((v, action, e) -> {
            if (action == EditorInfo.IME_ACTION_GO) {
                go.run();
                return true;
            }
            return false;
        });

        sheet.view(box).show();
    }

    private void pickFiles() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("video/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, REQ_PICK_FILES);
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_PICK_FILES || result != RESULT_OK || data == null) return;
        List<Uri> picked = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) picked.add(clip.getItemAt(i).getUri());
        } else if (data.getData() != null) {
            picked.add(data.getData());
        }
        if (picked.isEmpty()) return;
        List<String> uris = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        for (Uri u : picked) {
            try {
                getContentResolver().takePersistableUriPermission(
                        u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            uris.add(u.toString());
            titles.add(Util.displayName(this, u));
        }
        startPlayer(uris, titles, 0);
    }

    // ---- adapter ----------------------------------------------------------

    private final class RowAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int i) {
            return rows.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            View v = convert;
            if (v == null) {
                v = LayoutInflater.from(LibraryActivity.this)
                        .inflate(R.layout.item_video, parent, false);
            }
            Row r = rows.get(pos);
            ImageView thumb = v.findViewById(R.id.thumb);
            TextView titleView = v.findViewById(R.id.title);
            TextView meta = v.findViewById(R.id.meta);
            TextView duration = v.findViewById(R.id.duration);
            TextView badge = v.findViewById(R.id.badge);
            TextView chip = v.findViewById(R.id.chip);
            TextView chip2 = v.findViewById(R.id.chip2);
            ProgressBar progress = v.findViewById(R.id.progress);

            titleView.setText(r.name);
            duration.setVisibility(View.VISIBLE);
            int blue = 0xFF8FB4FF;
            if (r.folder) {
                int p = Util.dp(LibraryActivity.this, 18);
                thumb.setTag(null);
                thumb.setPadding(p, p, p, p);
                thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                thumb.setImageResource(R.drawable.ic_folder);
                thumb.setColorFilter(0xFF6F7585);
                duration.setText(Util.fmtClock(r.totalDuration));
                if (r.newCount > 0) {
                    badge.setVisibility(View.VISIBLE);
                    badge.setText(String.valueOf(Math.min(r.newCount, 99)));
                } else {
                    badge.setVisibility(View.GONE);
                }
                titleView.setTextColor(r.hasLast ? blue : 0xFFFFFFFF);
                meta.setText(r.parent == null ? "" : r.parent);
                chip.setText(r.count + (r.count == 1 ? " Video" : " Videos"));
                chip2.setVisibility(View.GONE);
                progress.setVisibility(View.GONE);
            } else {
                Video vid = r.video;
                thumb.setPadding(0, 0, 0, 0);
                thumb.setColorFilter(null);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                badge.setVisibility(View.GONE);
                duration.setText(Util.fmtClock(vid.duration));
                String id = vid.uri.toString();
                titleView.setTextColor(id.equals(Util.lastId(LibraryActivity.this))
                        ? blue : 0xFFFFFFFF);
                meta.setText(vid.dir == null ? "" : vid.dir);
                chip.setText(Util.fmtSize(vid.size));
                if (vid.height > 0) {
                    chip2.setVisibility(View.VISIBLE);
                    chip2.setText(vid.height + "p");
                } else {
                    chip2.setVisibility(View.GONE);
                }

                long resumeAt = Util.resumePos(LibraryActivity.this, id);
                long dur = Util.resumeDur(LibraryActivity.this, id);
                if (resumeAt > 0 && dur > 0) {
                    progress.setVisibility(View.VISIBLE);
                    progress.setMax(1000);
                    progress.setProgress((int) (1000L * resumeAt / dur));
                } else {
                    progress.setVisibility(View.GONE);
                }
                loadThumb(thumb, vid);
            }
            return v;
        }
    }

    private void loadThumb(ImageView view, Video v) {
        view.setTag(v.id);
        Bitmap cached = thumbs.get(v.id);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageDrawable(null);
        exec.execute(() -> {
            Bitmap b = null;
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    b = getContentResolver().loadThumbnail(v.uri, new Size(320, 180), null);
                } else {
                    b = MediaStore.Video.Thumbnails.getThumbnail(
                            getContentResolver(), v.id,
                            MediaStore.Video.Thumbnails.MINI_KIND, null);
                }
            } catch (Exception ignored) {
            }
            if (b == null) return;
            thumbs.put(v.id, b);
            Bitmap result = b;
            runOnUiThread(() -> {
                Object tag = view.getTag();
                if (tag instanceof Long && (Long) tag == v.id) {
                    view.setImageBitmap(result);
                    refreshGlass();
                }
            });
        });
    }
}
