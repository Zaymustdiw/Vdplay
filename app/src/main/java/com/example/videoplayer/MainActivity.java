package com.example.videoplayer;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

/**
 * Base video player: pick a video from the device (or open one from another
 * app) and play it with the standard play/pause/seek controls.
 */
public class MainActivity extends Activity {

    private static final int REQ_PICK_VIDEO = 1;
    private static final String KEY_URI = "uri";
    private static final String KEY_POS = "pos";

    private VideoView videoView;
    private TextView hint;
    private Uri currentUri;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        videoView = findViewById(R.id.video);
        hint = findViewById(R.id.hint);
        Button openButton = findViewById(R.id.open);

        MediaController controller = new MediaController(this);
        controller.setAnchorView(videoView);
        videoView.setMediaController(controller);

        videoView.setOnErrorListener((mp, what, extra) -> {
            Toast.makeText(this, "Can't play this video", Toast.LENGTH_SHORT).show();
            hint.setVisibility(View.VISIBLE);
            return true;
        });

        openButton.setOnClickListener(v -> pickVideo());

        Uri start = null;
        int startPos = 0;
        if (savedInstanceState != null) {
            String saved = savedInstanceState.getString(KEY_URI);
            if (saved != null) {
                start = Uri.parse(saved);
            }
            startPos = savedInstanceState.getInt(KEY_POS, 0);
        } else {
            Intent intent = getIntent();
            if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction())) {
                start = intent.getData();
            }
        }
        if (start != null) {
            play(start, startPos);
        }
    }

    private void pickVideo() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("video/*");
        startActivityForResult(intent, REQ_PICK_VIDEO);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_VIDEO && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            play(data.getData(), 0);
        }
    }

    private void play(Uri uri, int positionMs) {
        currentUri = uri;
        hint.setVisibility(View.GONE);
        videoView.setOnPreparedListener(mp -> {
            if (positionMs > 0) {
                videoView.seekTo(positionMs);
            }
            videoView.start();
        });
        videoView.setVideoURI(uri);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (videoView.isPlaying()) {
            videoView.pause();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (currentUri != null) {
            outState.putString(KEY_URI, currentUri.toString());
            outState.putInt(KEY_POS, videoView.getCurrentPosition());
        }
    }
}
