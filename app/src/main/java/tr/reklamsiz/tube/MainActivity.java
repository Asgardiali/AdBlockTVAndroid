package tr.reklamsiz.tube;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * YouTube TV (youtube.com/tv) arayüzünü tam ekran bir WebView'de açar ve reklamları 3 katmanda engeller:
 *  1) AdFilter: reklam sunucularına giden istekleri keser
 *  2) adblock.js: sayfa betikleri çalışmadan önce HTML'e gömülür, reklam verisini siler
 *  3) adblock.js yedek katmanı: yine de reklam görünürse atlar
 */
public class MainActivity extends Activity {

    private static final String TAG = "RekTV";
    private static final String START_URL = "https://www.youtube.com/tv";

    /**
     * YouTube TV arayüzü, tarayıcı kimliğine (User-Agent) göre davranır. İlki çalışmazsa
     * kumandada MENÜ veya KIRMIZI tuşuyla sıradakine geçilir (seçim hatırlanır).
     */
    private static final String[] USER_AGENTS = {
            "Mozilla/5.0 (PlayStation; PlayStation 5/2.26) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/13.0 Safari/605.1.15",
            "Mozilla/5.0 (SMART-TV; Linux; Tizen 6.0) AppleWebKit/537.36 (KHTML, like Gecko) 85.0.4183.93/6.0 TV Safari/537.36",
            "Mozilla/5.0 (Linux armv7l) Cobalt/21.lts.4.304718-gold (unlike Gecko) v8/8.8.278.8-jit gles Starboard/12, Unknown_TV_Unknown_2021/Unknown (Unknown, Unknown, Wired)"
    };
    private static final String[] UA_NAMES = {"PlayStation", "Tizen TV", "Cobalt"};

    private static final long EXIT_HOLD_MS = 1500;

    private WebView webView;
    private SharedPreferences prefs;
    private String adblockJs = "";
    private int uaIndex;
    private boolean errorShown = false;
    private long backDownTime = 0;
    private boolean exiting = false;
    private String defaultUa = "";

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        prefs = getSharedPreferences("rektv", MODE_PRIVATE);
        uaIndex = prefs.getInt("ua", 0);
        if (uaIndex < 0 || uaIndex >= USER_AGENTS.length) {
            uaIndex = 0;
        }
        adblockJs = readAsset("adblock.js");

        webView = new WebView(this);
        webView.setBackgroundColor(Color.BLACK);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        setContentView(webView, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // chrome://inspect ile (adb üzerinden) hata ayıklamaya izin verir
        WebView.setWebContentsDebuggingEnabled(true);

        WebSettings s = webView.getSettings();
        defaultUa = s.getUserAgentString();
        Log.i(TAG, "WebView varsayilan UA: " + defaultUa);
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(USER_AGENTS[uaIndex]);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new TubeClient());
        webView.setWebChromeClient(new TubeChromeClient());

        if (!prefs.getBoolean("hint_shown", false)) {
            prefs.edit().putBoolean("hint_shown", true).apply();
            Toast.makeText(this,
                    "Çıkış: GERİ tuşunu basılı tutun | MENÜ/KIRMIZI: tarayıcı kimliğini değiştir | YEŞİL: yenile",
                    Toast.LENGTH_LONG).show();
        }

        loadStart();
    }

    // ------------------------------------------------------------------ WebView istemcileri

    private final class TubeClient extends WebViewClient {

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();

            if (AdFilter.shouldBlock(uri)) {
                Log.d(TAG, "ENGEL " + uri);
                return emptyResponse();
            }

            if (request.isForMainFrame()
                    && "GET".equalsIgnoreCase(request.getMethod())
                    && AdFilter.isYouTubeTvPage(uri)) {
                return fetchWithInjection(request);
            }
            return null; // WebView normal şekilde yüklesin
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            // Yedek: HTML'e gömme başarısız olduysa betiği buradan da dene (betik kendini tekrar yüklemez)
            if (!errorShown && adblockJs.length() > 0) {
                view.evaluateJavascript(adblockJs, null);
            }
        }

        @SuppressWarnings("deprecation")
        @Override
        public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
            Log.e(TAG, "Sayfa hatasi " + errorCode + " " + description + " " + failingUrl);
            showError(description);
        }
    }

    private final class TubeChromeClient extends WebChromeClient {

        @Override
        public boolean onConsoleMessage(ConsoleMessage m) {
            Log.d(TAG, "JS: " + m.message() + " (" + m.sourceId() + ":" + m.lineNumber() + ")");
            return true;
        }

        @Override
        public Bitmap getDefaultVideoPoster() {
            // Bazı WebView sürümleri null poster yüzünden çöker
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        }

        @Override
        public void onPermissionRequest(PermissionRequest request) {
            request.deny(); // kamera/mikrofon vb. isteklerini reddet
        }
    }

    // ------------------------------------------------------------------ ağ yardımcıları

    private static WebResourceResponse emptyResponse() {
        Map<String, String> headers = new HashMap<>();
        headers.put("Access-Control-Allow-Origin", "*");
        return new WebResourceResponse("text/plain", "utf-8", 204, "No Content",
                headers, new ByteArrayInputStream(new byte[0]));
    }

    /**
     * Ana sayfayı kendimiz indirip adblock.js'i en başa gömeriz. Böylece betik, YouTube'un
     * kendi kodundan önce çalışır. Herhangi bir sorunda null döneriz ve WebView sayfayı normal yükler.
     * Dönen yanıta YouTube'un güvenlik başlıklarını (CSP) bilerek EKLEMİYORUZ; aksi halde gömülü betik engellenirdi.
     */
    private WebResourceResponse fetchWithInjection(WebResourceRequest request) {
        HttpURLConnection conn = null;
        try {
            String urlStr = request.getUrl().toString();
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(20000);

            for (Map.Entry<String, String> h : request.getRequestHeaders().entrySet()) {
                String k = h.getKey();
                if ("Accept-Encoding".equalsIgnoreCase(k)   // gzip'i HttpURLConnection kendisi çözsün
                        || "Cookie".equalsIgnoreCase(k)      // çerezleri CookieManager'dan alacağız
                        || "Range".equalsIgnoreCase(k)
                        || "X-Requested-With".equalsIgnoreCase(k)) {
                    continue;
                }
                conn.setRequestProperty(k, h.getValue());
            }
            String cookie = CookieManager.getInstance().getCookie(urlStr);
            if (cookie != null && cookie.length() > 0) {
                conn.setRequestProperty("Cookie", cookie);
            }

            int code = conn.getResponseCode();
            storeCookies(urlStr, conn);
            if (code != 200) {
                return null; // yönlendirme vb.: WebView kendisi halletsin
            }
            String type = conn.getContentType();
            if (type == null || !type.toLowerCase().startsWith("text/html")) {
                return null;
            }

            byte[] body = readAll(conn.getInputStream());
            String html = new String(body, "UTF-8");
            byte[] patched = inject(html).getBytes("UTF-8");

            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "no-store");
            Log.d(TAG, "Betik enjekte edildi: " + urlStr);
            return new WebResourceResponse("text/html", "utf-8", 200, "OK",
                    headers, new ByteArrayInputStream(patched));
        } catch (Exception e) {
            Log.w(TAG, "Enjeksiyon basarisiz, normal yukleme: " + e);
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static final Pattern HEAD_TAG = Pattern.compile("<head[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_TAG = Pattern.compile("<html[^>]*>", Pattern.CASE_INSENSITIVE);

    private String inject(String html) {
        String tag = "<script>" + adblockJs + "</script>";
        Matcher m = HEAD_TAG.matcher(html);
        if (m.find()) {
            return html.substring(0, m.end()) + tag + html.substring(m.end());
        }
        m = HTML_TAG.matcher(html);
        if (m.find()) {
            return html.substring(0, m.end()) + tag + html.substring(m.end());
        }
        // doctype'tan önce betik koymak sayfayı "quirks" moduna sokar; son çare olarak sona ekle
        return html + tag;
    }

    private static void storeCookies(String urlStr, HttpURLConnection conn) {
        CookieManager cm = CookieManager.getInstance();
        for (Map.Entry<String, List<String>> e : conn.getHeaderFields().entrySet()) {
            if (e.getKey() != null && "Set-Cookie".equalsIgnoreCase(e.getKey())) {
                for (String c : e.getValue()) {
                    cm.setCookie(urlStr, c);
                }
            }
        }
        cm.flush();
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private String readAsset(String name) {
        try {
            return new String(readAll(getAssets().open(name)), "UTF-8");
        } catch (IOException e) {
            Log.e(TAG, "Asset okunamadi: " + name, e);
            return "";
        }
    }

    // ------------------------------------------------------------------ sayfa yükleme / hata

    private void loadStart() {
        errorShown = false;
        webView.loadUrl(START_URL);
    }

    private String chromeVersion() {
        Matcher m = Pattern.compile("Chrome/([0-9]+)").matcher(defaultUa);
        return m.find() ? m.group(1) : "?";
    }

    private void showError(String description) {
        errorShown = true;
        String html = "<html><body style='background:#000;color:#fff;font-family:sans-serif;"
                + "padding:8%;font-size:28px;line-height:1.5'>"
                + "<h1>Bağlantı kurulamadı</h1>"
                + "<p>" + TextUtils.htmlEncode(String.valueOf(description)) + "</p>"
                + "<p>Tekrar denemek için <b>TAMAM</b> tuşuna basın. Çıkmak için <b>GERİ</b> tuşuna basın.</p>"
                + "<p style='color:#aaa;font-size:22px'>İnternet bağlantınızı kontrol edin. Sorun sürerse "
                + "'Android System WebView' güncel olmayabilir (Chrome sürümü: " + chromeVersion() + "). "
                + "MENÜ veya KIRMIZI tuş tarayıcı kimliğini değiştirir.</p>"
                + "</body></html>";
        webView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
    }

    private void cycleUserAgent() {
        uaIndex = (uaIndex + 1) % USER_AGENTS.length;
        prefs.edit().putInt("ua", uaIndex).apply();
        webView.getSettings().setUserAgentString(USER_AGENTS[uaIndex]);
        Toast.makeText(this, "Tarayıcı kimliği: " + UA_NAMES[uaIndex], Toast.LENGTH_SHORT).show();
        loadStart();
    }

    // ------------------------------------------------------------------ kumanda

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        int repeat = event.getRepeatCount();

        if (code == KeyEvent.KEYCODE_BACK) {
            if (down) {
                if (repeat == 0) {
                    backDownTime = SystemClock.uptimeMillis();
                    if (errorShown) {
                        finish();
                    } else {
                        sendEscapeToPage(); // YouTube TV'de "geri" = Escape (27)
                    }
                } else if (!exiting && SystemClock.uptimeMillis() - backDownTime > EXIT_HOLD_MS) {
                    exiting = true; // basılı tutma: çıkış
                    finish();
                }
            }
            return true;
        }

        if (down && repeat == 0) {
            if (errorShown && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) {
                loadStart();
                return true;
            }
            if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_PROG_RED) {
                cycleUserAgent();
                return true;
            }
            if (code == KeyEvent.KEYCODE_PROG_GREEN) {
                Toast.makeText(this, "Yenileniyor…", Toast.LENGTH_SHORT).show();
                loadStart();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void sendEscapeToPage() {
        webView.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE));
        webView.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE));
    }

    // ------------------------------------------------------------------ yaşam döngüsü

    @Override
    protected void onResume() {
        super.onResume();
        webView.onResume();
        webView.requestFocus();
    }

    @Override
    protected void onPause() {
        webView.onPause();
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ViewGroup parent = (ViewGroup) webView.getParent();
        if (parent != null) {
            parent.removeView(webView);
        }
        webView.destroy();
        super.onDestroy();
    }
}
