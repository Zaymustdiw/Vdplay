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
        Uri uri;
    }

    static final class Row {
        boolean folder;
        String name;
        long bucketId;
        int count;
        Video video;
    }

    private final List<Video> all = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private final ExecutorService exec = Executors.newFixedThreadPool(3);
    private final LruCache<Long, Bitmap> thumbs = new LruCache<>(120);

    private ListView list;
    private EditText search;
    private TextView tabFolders;
    private TextView tabVideos;
    private TextView path;
    private TextView headerCount;
    private View emptyBox;
    private TextView emptyText;
    private Button btnGrant;
    private RowAdapter adapter;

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
        getWindow().setStatusBarColor(0xFF1A2745);
        getWindow().setNavigationBarColor(0xFF07080C);

        list = findViewById(R.id.list);
        search = findViewById(R.id.search);
        tabFolders = findViewById(R.id.tab_folders);
        tabVideos = findViewById(R.id.tab_videos);
        path = findViewById(R.id.path);
        headerCount = findViewById(R.id.header_count);
        emptyBox = findViewById(R.id.empty_box);
        emptyText = findViewById(R.id.empty_text);
        btnGrant = findViewById(R.id.btn_grant);

        sort = Util.prefs(this).getInt("sort", SORT_DATE);

        adapter = new RowAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> onRowClicked(rows.get(pos)));

        tabFolders.setOnClickListener(v -> {
            showFolders = true;
            openBucket = Long.MIN_VALUE;
            rebuild();
        });
        tabVideos.setOnClickListener(v -> {
            showFolders = false;
            openBucket = Long.MIN_VALUE;
            rebuild();
        });

        ImageButton btnSearch = findViewById(R.id.btn_search);
        btnSearch.setOnClickListener(v -> toggleSearch());
        findViewById(R.id.btn_sort).setOnClickListener(v -> showSortDialog());
        findViewById(R.id.btn_url).setOnClickListener(v -> showUrlDialog());
        findViewById(R.id.btn_file).setOnClickListener(v -> pickFiles());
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
                    MediaStore.Video.Media.BUCKET_DISPLAY_NAME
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
                        found.add(v);
                    }
                }
            } catch (Exception ignored) {
            }
            runOnUiThread(() -> {
                all.clear();
                all.addAll(found);
                rebuild();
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
            for (Video v : filtered) {
                Row r = folders.get(v.bucketId);
                if (r == null) {
                    r = new Row();
                    r.folder = true;
                    r.name = v.bucket;
                    r.bucketId = v.bucketId;
                    folders.put(v.bucketId, r);
                }
                r.count++;
            }
            List<Row> sorted = new ArrayList<>(folders.values());
            Collections.sort(sorted, (a, b) -> a.name.compareToIgnoreCase(b.name));
            rows.addAll(sorted);
        } else {
            sortVideos(filtered);
            for (Video v : filtered) rows.add(videoRow(v));
        }

        int on = 0xFFFFFFFF;
        int off = 0xFF9AA6BD;
        tabFolders.setTextColor(showFolders ? on : off);
        tabVideos.setTextColor(showFolders ? off : on);
        tabFolders.setBackgroundResource(showFolders ? R.drawable.bg_tab_on : 0);
        tabVideos.setBackgroundResource(showFolders ? 0 : R.drawable.bg_tab_on);
        headerCount.setText(all.size() + (all.size() == 1 ? " video" : " videos"));

        if (insideFolder) {
            path.setVisibility(View.VISIBLE);
            path.setText("‹  " + openBucketName);
            path.setOnClickListener(v -> onBackPressed());
        } else {
            path.setVisibility(View.GONE);
        }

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
        input.setHintTextColor(0xFF8A94A8);
        input.setBackgroundResource(R.drawable.bg_glass_pill);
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
            TextView title = v.findViewById(R.id.title);
            TextView meta = v.findViewById(R.id.meta);
            TextView duration = v.findViewById(R.id.duration);
            ProgressBar progress = v.findViewById(R.id.progress);

            title.setText(r.name);
            if (r.folder) {
                thumb.setTag(null);
                thumb.setScaleType(ImageView.ScaleType.CENTER);
                thumb.setImageResource(R.drawable.ic_folder);
                thumb.setColorFilter(0xFF9EC0FF);
                duration.setVisibility(View.GONE);
                progress.setVisibility(View.GONE);
                meta.setText(r.count + (r.count == 1 ? " video" : " videos"));
            } else {
                Video vid = r.video;
                thumb.setColorFilter(null);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                duration.setVisibility(View.VISIBLE);
                duration.setText(Util.fmtTime(vid.duration));
                meta.setText(Util.fmtSize(vid.size)
                        + (showFolders && openBucket == Long.MIN_VALUE || !query.isEmpty()
                        ? "  •  " + vid.bucket : ""));

                String id = vid.uri.toString();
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
                }
            });
        });
    }
}
