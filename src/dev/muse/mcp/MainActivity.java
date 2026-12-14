package dev.muse.mcp;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Setup screen: import credentials, start/stop, see the public URL and the log. */
public class MainActivity extends Activity {
    private static final int REQ_IMPORT = 1;

    private EditText portField;
    private EditText tokenField;
    private EditText tunnelTokenField;
    private EditText ngrokTokenField;
    private EditText publicUrlField;
    private CheckBox tunnelBox;
    private TextView statusView;
    private TextView urlView;
    private TextView logView;
    private ScrollView logScroll;
    private Button startButton;

    private final Handler handler = new Handler();
    private final Runnable poll = new Runnable() {
        public void run() {
            render();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        loadFields();
        if (getIntent() != null && getIntent().hasExtra(McpService.EXTRA_CONFIG)) {
            applyConfig(getIntent().getStringExtra(McpService.EXTRA_CONFIG));
        } else if (Config.isConfigured(this) && !State.isServerRunning()) {
            sendService(McpService.ACTION_START);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.hasExtra(McpService.EXTRA_CONFIG)) {
            applyConfig(intent.getStringExtra(McpService.EXTRA_CONFIG));
        }
    }

    private void applyConfig(String json) {
        try {
            Config.applyJson(this, new JSONObject(json));
            loadFields();
            restartService();
            toast("Setup imported");
        } catch (Exception e) {
            toast("Import failed: " + e.getMessage());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(poll);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(poll);
        super.onPause();
    }

    private View buildUi() {
        int pad = dp(16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Muse MCP");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText("Gmail filter tools over MCP. Import the setup file once, then keep the "
                + "service running: the public URL below is what the WhatsApp side calls.");
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setPadding(0, dp(6), 0, dp(12));
        root.addView(hint);

        statusView = new TextView(this);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        root.addView(statusView);

        urlView = new TextView(this);
        urlView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        urlView.setTextIsSelectable(true);
        urlView.setPadding(0, dp(10), 0, dp(10));
        root.addView(urlView);

        LinearLayout statusButtons = new LinearLayout(this);
        statusButtons.setOrientation(LinearLayout.HORIZONTAL);
        startButton = button("Start");
        startButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (State.isServerRunning()) {
                    sendService(McpService.ACTION_STOP);
                } else {
                    saveFields();
                    sendService(McpService.ACTION_START);
                }
            }
        });
        statusButtons.addView(startButton, weight());
        Button copy = button("Copy URL");
        copy.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String url = State.tunnelUrl();
                if (url.isEmpty()) {
                    toast("No public URL yet");
                    return;
                }
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("MCP URL", url + "/mcp"));
                toast("Copied " + url + "/mcp");
            }
        });
        statusButtons.addView(copy, weight());
        root.addView(statusButtons);

        root.addView(label("Setup file (token + Google credentials)"));
        Button importButton = button("Import setup file");
        importButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                startActivityForResult(intent, REQ_IMPORT);
            }
        });
        root.addView(importButton);

        root.addView(label("MCP token"));
        tokenField = secretField();
        root.addView(tokenField);

        root.addView(label("Port"));
        portField = field(true);
        root.addView(portField);

        tunnelBox = new CheckBox(this);
        tunnelBox.setText("Public tunnel");
        root.addView(tunnelBox);

        root.addView(label("Named tunnel token (optional, gives a stable URL)"));
        tunnelTokenField = secretField();
        root.addView(tunnelTokenField);

        root.addView(label("ngrok authtoken (fixed URL, from the ngrok dashboard)"));
        ngrokTokenField = secretField();
        root.addView(ngrokTokenField);

        root.addView(label("Public hostname (ngrok domain or named-tunnel hostname)"));
        publicUrlField = field(false);
        root.addView(publicUrlField);

        Button save = button("Save and restart");
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                saveFields();
                restartService();
            }
        });
        root.addView(save);

        root.addView(label("Log"));
        logView = new TextView(this);
        logView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        logView.setTypeface(android.graphics.Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        logScroll = new ScrollView(this);
        logScroll.addView(logView);
        logScroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(260)));
        root.addView(logScroll);

        ScrollView page = new ScrollView(this);
        page.addView(root);
        return page;
    }

    private void loadFields() {
        portField.setText(String.valueOf(Config.port(this)));
        tokenField.setText(Config.token(this));
        tunnelTokenField.setText(Config.tunnelToken(this));
        ngrokTokenField.setText(Config.ngrokToken(this));
        publicUrlField.setText(Config.publicUrl(this));
        tunnelBox.setChecked(Config.tunnelEnabled(this));
    }

    private void saveFields() {
        int port = 8787;
        try {
            port = Integer.parseInt(portField.getText().toString().trim());
        } catch (NumberFormatException ignored) {
        }
        Config.setPort(this, port);
        Config.setTunnelEnabled(this, tunnelBox.isChecked());
        Config.setTunnelToken(this, tunnelTokenField.getText().toString());
        Config.setNgrokToken(this, ngrokTokenField.getText().toString());
        Config.setPublicUrl(this, publicUrlField.getText().toString());
        Config.prefs(this).edit()
                .putString("token", tokenField.getText().toString().trim())
                .apply();
    }

    private void restartService() {
        sendService(McpService.ACTION_STOP);
        handler.postDelayed(new Runnable() {
            public void run() {
                sendService(McpService.ACTION_START);
            }
        }, 400);
    }

    private void sendService(String action) {
        Intent intent = new Intent(this, McpService.class).setAction(action);
        if (McpService.ACTION_START.equals(action)) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_IMPORT || resultCode != RESULT_OK || data == null) {
            return;
        }
        Uri uri = data.getData();
        if (uri == null) {
            return;
        }
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
            }
            in.close();
            Config.applyJson(this, new JSONObject(buf.toString("UTF-8")));
            loadFields();
            toast("Setup imported");
            restartService();
        } catch (Exception e) {
            toast("Import failed: " + e.getMessage());
        }
    }

    private void render() {
        boolean running = State.isServerRunning();
        startButton.setText(running ? "Stop" : "Start");
        StringBuilder status = new StringBuilder();
        status.append(running
                ? "Server: listening on port " + State.port()
                : "Server: stopped");
        status.append('\n').append(Config.hasGmail(this)
                ? "Gmail: configured" : "Gmail: no refresh token yet");
        if (!Config.isConfigured(this)) {
            status.append('\n').append("Import a setup file to begin");
        }
        statusView.setText(status.toString());

        String url = State.tunnelUrl();
        String tunnelState = State.tunnelState();
        if (!url.isEmpty()) {
            urlView.setText(url + "/mcp");
        } else if ("starting".equals(tunnelState)) {
            urlView.setText("Tunnel: starting…");
        } else if ("failed".equals(tunnelState) || "down".equals(tunnelState)) {
            urlView.setText("Tunnel: " + tunnelState + " (see log)");
        } else {
            urlView.setText("Tunnel: off");
        }

        StringBuilder log = new StringBuilder();
        for (String line : State.logLines()) {
            log.append(line).append('\n');
        }
        logView.setText(log.toString());
        // scrollTo (not fullScroll) keeps the parent page still: focus-based scrolling
        // would drag the whole screen down on every refresh.
        logScroll.post(new Runnable() {
            public void run() {
                logScroll.scrollTo(0, logView.getBottom());
            }
        });
    }

    private TextView label(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        view.setPadding(0, dp(12), 0, dp(4));
        return view;
    }

    /** Credentials are masked so a screenshot or shoulder-surf does not leak them. */
    private EditText secretField() {
        EditText edit = field(false);
        edit.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return edit;
    }

    private EditText field(boolean numeric) {
        EditText edit = new EditText(this);
        edit.setSingleLine(true);
        if (numeric) {
            edit.setInputType(InputType.TYPE_CLASS_NUMBER);
        }
        return edit;
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        return b;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        return p;
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics());
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
