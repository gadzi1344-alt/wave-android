package app.wave;

import android.app.*;
import android.app.DownloadManager;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.*;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private final Map<Integer, WebView> tabs = new HashMap<>();
    private WebView ui;
    private FrameLayout root, pages;
    private LinearLayout column;
    private int current;
    private View video;
    private ValueCallback<Uri[]> picker;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        root = new FrameLayout(this);
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        ui = new WebView(this);          // интерфейс: только локальный файл
        ui.getSettings().setJavaScriptEnabled(true);
        ui.getSettings().setDomStorageEnabled(true);
        ui.setWebChromeClient(new WebChromeClient());
        ui.addJavascriptInterface(new Bridge(), "app"); // сайтам этот мост не выдаётся
        pages = new FrameLayout(this);
        column.addView(ui, new LinearLayout.LayoutParams(-1, -1));
        column.addView(pages, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(column);
        setContentView(root);
        String start = getIntent().getDataString();
        ui.setWebViewClient(new WebViewClient() {
            boolean sent;
            @Override public void onPageFinished(WebView v, String url) {
                if (!sent && start != null) js("openUrl", start);
                sent = true;
            }
        });
        ui.loadUrl("file:///android_asset/ui.html");
    }

    private void js(String fn, Object... args) {
        StringBuilder s = new StringBuilder(fn).append('(');
        for (int i = 0; i < args.length; i++)
            s.append(i > 0 ? "," : "").append(args[i] instanceof String ? JSONObject.quote((String) args[i]) : args[i]);
        ui.evaluateJavascript(s.append(')').toString(), null);
    }

    private WebView create(int id) {
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setAllowFileAccess(false);
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String scheme = r.getUrl().getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) return false;
                if (r.hasGesture()) try {
                    startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl()).addCategory(Intent.CATEGORY_BROWSABLE));
                } catch (Exception ignored) { }
                return true;
            }
            @Override public void doUpdateVisitedHistory(WebView v, String url, boolean reload) { js("visited", id, url); }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onReceivedTitle(WebView v, String title) { js("titled", id, title); }
            @Override public void onProgressChanged(WebView v, int p) { js("progress", id, p); }
            @Override public void onShowCustomView(View view, CustomViewCallback cb) {
                video = view; root.addView(view); column.setVisibility(View.GONE);
                getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            }
            @Override public void onHideCustomView() {
                root.removeView(video); video = null; column.setVisibility(View.VISIBLE);
                getWindow().getDecorView().setSystemUiVisibility(0);
            }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (picker != null) picker.onReceiveValue(null);
                picker = cb;
                try { startActivityForResult(params.createIntent(), 1); } catch (Exception e) { picker = null; return false; }
                return true;
            }
        });
        w.setDownloadListener((url, agent, disposition, mime, length) -> {
            if (!url.startsWith("http")) return;
            String name = URLUtil.guessFileName(url, disposition, mime);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null) r.addRequestHeader("Cookie", cookie);
            r.addRequestHeader("User-Agent", agent);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
            Toast.makeText(this, "Загружаю " + name, Toast.LENGTH_SHORT).show();
        });
        pages.addView(w);
        tabs.put(id, w);
        return w;
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (picker != null) picker.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
        picker = null;
    }
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.getDataString() != null) js("openUrl", i.getDataString());
    }
    @Override public void onBackPressed() {
        WebView w = tabs.get(current);
        if (video != null) w.getWebChromeClient().onHideCustomView();
        else js("goBack", w != null && w.canGoBack());
    }

    public class Bridge {
        @JavascriptInterface public void load(int id, String url) {
            runOnUiThread(() -> (tabs.containsKey(id) ? tabs.get(id) : create(id)).loadUrl(url));
        }
        // bar: высота панели в dp; 0 значит интерфейс на весь экран
        @JavascriptInterface public void show(int id, int bar) {
            runOnUiThread(() -> {
                current = id;
                for (Map.Entry<Integer, WebView> e : tabs.entrySet())
                    e.getValue().setVisibility(e.getKey() == id ? View.VISIBLE : View.GONE);
                int h = bar == 0 ? -1 : Math.round(bar * getResources().getDisplayMetrics().density);
                ui.setLayoutParams(new LinearLayout.LayoutParams(-1, h));
                pages.setVisibility(bar == 0 ? View.GONE : View.VISIBLE);
            });
        }
        @JavascriptInterface public void action(int id, String what) {
            runOnUiThread(() -> {
                WebView w = tabs.get(id);
                if (what.equals("exit")) finish();
                else if (what.equals("downloads")) startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
                else if (w == null) return;
                else if (what.equals("back")) w.goBack();
                else if (what.equals("forward")) w.goForward();
                else if (what.equals("reload")) w.reload();
                else if (what.equals("close")) { pages.removeView(w); tabs.remove(id); w.destroy(); }
            });
        }
    }
}
