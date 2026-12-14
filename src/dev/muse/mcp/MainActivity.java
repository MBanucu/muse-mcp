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
import android.view.Gravity;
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

/**
 * Setup screen with three tabs: Status (server state and public URL), Setup
 * (credentials and tunnel) and Log. Everything is built in code, no resources.
 */
public class MainActivity extends Activity {
    private static final int REQ_IMPORT = 1;
    private static final String[] TAB_NAMES = {"Status", "Setup", "Log"};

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

    private final Button[] tabs = new Button[TAB_NAMES.length];
    private final View[] pages = new View[TAB_NAMES.length];
    private int tab;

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
        tab = savedInstanceState == null ? 0 : savedInstanceState.getInt("tab", 0);
        selectTab(tab);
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

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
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
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int index = i;
            Button button = new Button(this);
            button.setText(TAB_NAMES[i]);
            button.setAllCaps(false);
            button.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    selectTab(index);
                }
            });
            tabRow.addView(button, weight());
            tabs[i] = button;
        }
        root.addView(tabRow);

        pages[0] = buildStatusPage();
        pages[1] = buildSetupPage();
        pages[2] = buildLogPage();
        for (View page : pages) {
            root.addView(page, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        return root;
    }

    private View buildStatusPage() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView hint = new TextView(this);
        hint.setText("Gmail filter tools over MCP. Keep the service running: the URL "
                + "below is what the WhatsApp side calls.");
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        box.addView(hint);

        statusView = new TextView(this);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        statusView.setPadding(0, dp(16), 0, dp(4));
        box.addView(statusView);

        urlView = new TextView(this);
        urlView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        urlView.setTextIsSelectable(true);
        urlView.setPadding(0, dp(4), 0, dp(16));
        box.addView(urlView);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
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
        buttons.addView(startButton, weight());

        Button copy = button("Copy URL");
        copy.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String url = State.tunnelUrl();
                if (url.isEmpty()) {
                    toast("No public URL yet");
                    return;
                }
                ClipboardManager cm = (ClipboardManager) getSystemService(
                        Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("MCP URL", url + "/mcp"));
                toast("Copied " + url + "/mcp");
            }
        });
        buttons.addView(copy, weight());
        box.addView(buttons);

        Button setup = button("Open setup");
        setup.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                selectTab(1);
            }
        });
        LinearLayout.LayoutParams setupParams = fullWidth();
        setupParams.topMargin = dp(12);
        box.addView(setup, setupParams);

        return wrap(box);
    }

    private View buildSetupPage() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        box.addView(label("Setup file (token + Google credentials)"));
        Button importButton = button("Import setup file");
        importButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                startActivityForResult(intent, REQ_IMPORT);
            }
        });
        box.addView(importButton);

        box.addView(label("MCP token (long-press to show)"));
        tokenField = secretField();
        LinearLayout tokenRow = new LinearLayout(this);
        tokenRow.setOrientation(LinearLayout.HORIZONTAL);
        tokenRow.addView(tokenField, weight());
        Button copyToken = button("Copy");
        copyToken.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String token = tokenField.getText().toString().trim();
                if (token.isEmpty()) {
                    toast("No token set");
                    return;
                }
                ClipboardManager cm = (ClipboardManager) getSystemService(
                        Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("MCP token", token));
                toast("MCP token copied");
            }
        });
        tokenRow.addView(copyToken, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        box.addView(tokenRow);

        box.addView(label("Port"));
        portField = field(true);
        box.addView(portField);

        tunnelBox = new CheckBox(this);
        tunnelBox.setText("Public tunnel");
        tunnelBox.setPadding(0, dp(12), 0, dp(4));
        box.addView(tunnelBox);

        box.addView(label("ngrok authtoken (fixed URL; long-press to show)"));
        ngrokTokenField = secretField();
        box.addView(ngrokTokenField);

        box.addView(label("Public hostname (ngrok domain or named-tunnel hostname)"));
        publicUrlField = field(false);
        box.addView(publicUrlField);

        box.addView(label("Named tunnel token (optional, Cloudflare; long-press to show)"));
        tunnelTokenField = secretField();
        box.addView(tunnelTokenField);

        Button save = button("Save and restart");
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                saveFields();
                restartService();
                selectTab(0);
            }
        });

        // The form scrolls, the save button stays pinned at the bottom so it is
        // always reachable without scrolling through the fields.
        int pad = dp(16);
        box.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(pad, dp(4), pad, pad);
        page.addView(save, params);
        return page;
    }

    private View buildLogPage() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        Button clear = button("Clear log");
        clear.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                State.clearLog();
                render();
            }
        });
        box.addView(clear);

        logView = new TextView(this);
        logView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        logView.setTypeface(android.graphics.Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        logScroll = new ScrollView(this);
        logScroll.setPadding(0, dp(8), 0, 0);
        logScroll.addView(logView);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        box.addView(logScroll, params);

        return wrap(box, false);
    }

    /** Puts a padded column inside a ScrollView so short pages still scroll. */
    private View wrap(View content) {
        return wrap(content, true);
    }

    private View wrap(View content, boolean scrollable) {
        int pad = dp(16);
        if (content instanceof LinearLayout) {
            content.setPadding(pad, pad, pad, pad);
        }
        if (!scrollable) {
            return content;
        }
        ScrollView page = new ScrollView(this);
        page.addView(content);
        return page;
    }

    private void selectTab(int index) {
        tab = index;
        for (int i = 0; i < TAB_NAMES.length; i++) {
            boolean active = i == index;
            pages[i].setVisibility(active ? View.VISIBLE : View.GONE);
            tabs[i].setTextColor(active ? 0xFFFFFFFF : 0xFF9E9E9E);
            tabs[i].setBackgroundColor(active ? 0xFF3F51B5 : 0x00000000);
        }
        render();
    }

    private void loadFields() {
        portField.setText(String.valueOf(Config.port(this)));
        tokenField.setText(Config.token(this));
        ngrokTokenField.setText(Config.ngrokToken(this));
        tunnelTokenField.setText(Config.tunnelToken(this));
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
        Config.setNgrokToken(this, ngrokTokenField.getText().toString());
        Config.setTunnelToken(this, tunnelTokenField.getText().toString());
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
        status.append('\n').append("Tunnel: ").append(tunnelText());
        if (!Config.isConfigured(this)) {
            status.append('\n').append("Import a setup file to begin");
        }
        statusView.setText(status.toString());

        String url = State.tunnelUrl();
        urlView.setText(url.isEmpty() ? "No public URL" : url + "/mcp");

        StringBuilder log = new StringBuilder();
        for (String line : State.logLines()) {
            log.append(line).append('\n');
        }
        logView.setText(log.toString());
        // scrollTo (not fullScroll) keeps the page still: focus-based scrolling
        // would drag the whole screen down on every refresh.
        logScroll.post(new Runnable() {
            public void run() {
                logScroll.scrollTo(0, logView.getBottom());
            }
        });
    }

    private String tunnelText() {
        String state = State.tunnelState();
        if ("up".equals(state) || "named".equals(state)) {
            return "up";
        }
        if ("starting".equals(state)) {
            return "starting…";
        }
        return state;
    }

    private TextView label(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        view.setPadding(0, dp(12), 0, dp(4));
        return view;
    }

    /**
     * Credentials stay masked so a screenshot or a look over the shoulder does not
     * leak them; a long press reveals the value until the next long press.
     */
    private EditText secretField() {
        final EditText edit = field(false);
        edit.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        edit.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                boolean hidden = edit.getTransformationMethod()
                        instanceof android.text.method.PasswordTransformationMethod;
                edit.setTransformationMethod(hidden ? null
                        : android.text.method.PasswordTransformationMethod.getInstance());
                edit.setSelection(edit.getText().length());
                toast(hidden ? "Visible until long-pressed again" : "Hidden");
                return true;
            }
        });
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
        b.setAllCaps(false);
        return b;
    }

    /** Half-width slot for buttons sharing a horizontal row. */
    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    /** Full-width slot for buttons stacked in a column. */
    private LinearLayout.LayoutParams fullWidth() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics());
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
