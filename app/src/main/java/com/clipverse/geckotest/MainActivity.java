package com.clipverse.geckotest;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoView;

import java.net.URLEncoder;
import java.util.List;

/** A small browser on GeckoView (Firefox's engine), to test Google sign-in. */
public class MainActivity extends Activity {

    private static GeckoRuntime runtime;
    static final String START = "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmyaccount.google.com%2F";

    private GeckoSession session;
    private EditText address;
    private boolean canBack = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xFF1A1333);
        bar.setPadding((int) (6 * d), (int) (4 * d), (int) (6 * d), (int) (4 * d));
        TextView back = new TextView(this);
        back.setText("←");
        back.setTextSize(22f);
        back.setTextColor(0xFFF2C14E);
        back.setPadding((int) (10 * d), 0, (int) (10 * d), 0);
        back.setOnClickListener(v -> { if (canBack) session.goBack(); });
        address = new EditText(this);
        address.setSingleLine();
        address.setTextSize(14f);
        address.setTextColor(Color.WHITE);
        address.setHintTextColor(0xFF9A93B5);
        address.setHint("Type a web address");
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        address.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_GO || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                go(address.getText().toString());
                return true;
            }
            return false;
        });
        Button google = new Button(this);
        google.setText("Google login");
        google.setOnClickListener(v -> go(START));
        bar.addView(back);
        bar.addView(address, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(google);

        GeckoView view = new GeckoView(this);
        root.addView(bar);
        root.addView(view, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        if (runtime == null) runtime = GeckoRuntime.create(this);
        session = new GeckoSession();
        session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override
            public void onLocationChange(GeckoSession s, String url,
                                         List<GeckoSession.PermissionDelegate.ContentPermission> perms,
                                         Boolean hasUserGesture) {
                if (url != null && !address.hasFocus()) address.setText(url);
            }

            @Override
            public void onCanGoBack(GeckoSession s, boolean canGoBack) {
                canBack = canGoBack;
            }
        });
        session.open(runtime);
        view.setSession(session);
        String start = getIntent() != null && getIntent().getDataString() != null ? getIntent().getDataString() : START;
        go(start);
    }

    private void go(String text) {
        String url = text.trim();
        if (url.isEmpty()) return;
        if (!url.startsWith("http")) {
            try {
                url = url.contains(".") && !url.contains(" ") ? "https://" + url
                        : "https://www.google.com/search?q=" + URLEncoder.encode(url, "UTF-8");
            } catch (Exception e) {
                return;
            }
        }
        address.clearFocus();
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(), 0);
        session.loadUri(url);
    }

    @Override
    public void onBackPressed() {
        if (canBack) session.goBack();
        else super.onBackPressed();
    }
}
