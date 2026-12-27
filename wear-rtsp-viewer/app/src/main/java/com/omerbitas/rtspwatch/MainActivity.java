package com.omerbitas.rtspwatch;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Lists saved streams. Tap to watch, long-press to delete.
 *
 * <p>The app icon opens the live view directly ({@link LiveActivity}); this list only appears
 * when no stream is saved yet.
 *
 * <p>Also the setup screen for Home Assistant (viewing away from home): URL, access token and
 * camera entity are entered here and kept on the watch, so no secret has to be built into the APK.
 * The "Camera setup" launcher entry opens this screen any time.
 *
 * <p>Everything can also be set from a computer instead of the watch keyboard:
 * {@code adb shell am start -n com.omerbitas.rtspwatch/.MainActivity --es add_url "rtsp://..."
 * --es ha_url "https://....ui.nabu.casa" --es ha_token "..." --es ha_camera "camera.x"}
 */
public class MainActivity extends Activity {

    static final String EXTRA_ADD_URL = "add_url";

    private StreamStore store;
    private LinearLayout list;
    private TextView empty;
    private TextView hint;
    private EditText input;
    private EditText haUrl;
    private EditText haToken;
    private EditText haCamera;
    private TextView haStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        store = new StreamStore(this);
        list = findViewById(R.id.stream_list);
        empty = findViewById(R.id.empty);
        hint = findViewById(R.id.hint);
        input = findViewById(R.id.url_input);

        findViewById(R.id.add_button).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addStream(input.getText().toString());
            }
        });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId != EditorInfo.IME_ACTION_DONE) return false;
                addStream(input.getText().toString());
                return true;
            }
        });
        haUrl = findViewById(R.id.ha_url_input);
        haToken = findViewById(R.id.ha_token_input);
        haCamera = findViewById(R.id.ha_camera_input);
        haStatus = findViewById(R.id.ha_status);
        haUrl.setText(HomeAssistant.savedUrl(this));
        haCamera.setText(HomeAssistant.savedCamera(this));
        findViewById(R.id.ha_save_button).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveHomeAssistant(haUrl.getText().toString(), haToken.getText().toString(),
                        haCamera.getText().toString());
            }
        });
        // Lets the rotating bezel / crown scroll the list.
        findViewById(R.id.scroll).requestFocus();

        handleIntent(getIntent());
        render();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
        render();
    }

    private void handleIntent(Intent intent) {
        String url = intent != null ? intent.getStringExtra(EXTRA_ADD_URL) : null;
        if (url != null) {
            intent.removeExtra(EXTRA_ADD_URL);
            addStream(url);
        }
        String haUrlExtra = intent != null ? intent.getStringExtra("ha_url") : null;
        if (haUrlExtra != null) {
            String token = intent.getStringExtra("ha_token");
            String camera = intent.getStringExtra("ha_camera");
            intent.removeExtra("ha_url");
            intent.removeExtra("ha_token");
            intent.removeExtra("ha_camera");
            saveHomeAssistant(haUrlExtra, token != null ? token : "",
                    camera != null ? camera : HomeAssistant.savedCamera(this));
            haUrl.setText(HomeAssistant.savedUrl(this));
            haCamera.setText(HomeAssistant.savedCamera(this));
        }
    }

    private void saveHomeAssistant(String url, String token, String camera) {
        if (url.trim().isEmpty() || camera.trim().isEmpty()
                || (token.trim().isEmpty() && !HomeAssistant.hasToken(this))) {
            Toast.makeText(this, R.string.ha_missing, Toast.LENGTH_SHORT).show();
            return;
        }
        HomeAssistant.save(this, url, token, camera);
        haToken.getText().clear();
        Toast.makeText(this, R.string.ha_saved, Toast.LENGTH_SHORT).show();
        render();
    }

    private void addStream(String raw) {
        String url = raw.trim();
        String lower = url.toLowerCase();
        if (!lower.startsWith("rtsp://") && !lower.startsWith("rtsps://")) {
            Toast.makeText(this, R.string.invalid_url, Toast.LENGTH_SHORT).show();
            return;
        }
        store.add(url);
        input.getText().clear();
        render();
    }

    private void render() {
        List<StreamStore.Stream> streams = store.load();
        list.removeAllViews();
        empty.setVisibility(streams.isEmpty() ? View.VISIBLE : View.GONE);
        hint.setVisibility(streams.isEmpty() ? View.GONE : View.VISIBLE);
        haStatus.setText(HomeAssistant.fromResources(this) != null ? R.string.ha_status_set : R.string.ha_status_unset);

        int pad = dp(12);
        for (int i = 0; i < streams.size(); i++) {
            final int index = i;
            final StreamStore.Stream stream = streams.get(i);
            TextView row = new TextView(this);
            row.setText(stream.label());
            row.setTextColor(0xFFFFFFFF);
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            row.setMaxLines(2);
            row.setPadding(pad, pad, pad, pad);
            row.setBackgroundResource(R.drawable.stream_item_bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(6);
            row.setLayoutParams(lp);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this, PlayerActivity.class)
                            .putExtra(PlayerActivity.EXTRA_URL, stream.url));
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    store.remove(index);
                    Toast.makeText(MainActivity.this, R.string.deleted, Toast.LENGTH_SHORT).show();
                    render();
                    return true;
                }
            });
            list.addView(row);
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
