package com.peptv.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.content.res.Configuration;
import android.util.Rational;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.io.File;

/**
 * PèpTV — écran principal : WebView du site + splash (5 modèles, choisis dans l'admin) + page hors-ligne
 * + plein écran vidéo en paysage + pont JavaScript "PepApp" (notifications, paysage, retour).
 */
public class MainActivity extends Activity {
    private static final int REQ_FILE = 41;
    private static final int REQ_NOTIF = 42;

    private WebView web;
    private FrameLayout root;
    private View splash;
    private WebView offline;
    private View customView;
    private WebChromeClient.CustomViewCallback customCb;
    private boolean jsLandscape = false;
    /** PiP: TV a ap jwe (JS la di nou sa) + nou te nan PiP (pou kanpe videyo a si moun nan fèmen ti fenèt la). */
    private volatile boolean tvPlaying = false;
    private boolean wasInPip = false;
    private ConnectivityManager.NetworkCallback netCb;
    private ValueCallback<Uri[]> fileCb;
    private boolean splashDone = false;
    private final Handler ui = new Handler(Looper.getMainLooper());
    static volatile MainActivity current;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        current = this;
        Notifier.channels(this);
        CrashLog.install(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        root = new FrameLayout(this);
        root.setBackgroundColor(RemoteConfig.color(this, "status_bg", R.color.splash_bg));

        web = new WebView(this);
        web.setBackgroundColor(RemoteConfig.color(this, "brand", R.color.brand));
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));

        offline = buildOffline();
        offline.setVisibility(View.GONE);
        root.addView(offline, new FrameLayout.LayoutParams(-1, -1));

        splash = buildSplash();
        root.addView(splash, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        applyStatusBar();
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                    if (customView != null) { v.setPadding(0, 0, 0, 0); return WindowInsets.CONSUMED; }
                    Insets s = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                    v.setPadding(s.left, s.top, s.right, s.bottom);
                    return WindowInsets.CONSUMED;
                }
            });
        }
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, new OnBackInvokedCallback() {
                @Override public void onBackInvoked() { handleBack(); }
            });
        }

        setupWeb();
        new Thread(new Runnable() {
            @Override public void run() {
                Context ac = getApplicationContext();
                CrashLog.upload(ac);
                boolean changed = RemoteConfig.refresh(ac);
                RemoteConfig.cacheSplashImages(ac);
                if (changed) ui.post(new Runnable() { @Override public void run() { applyStatusBar(); PepApplication.initOneSignal(ac); } });
            }
        }).start();
        String start = Api.base(this) + getString(R.string.start_path);
        String open = trustedOpenUrl(getIntent());
        if (open == null) open = PepApplication.takePendingOpen();
        if (state != null) web.restoreState(state);
        else web.loadUrl(resolve(open, start));
        watchNetwork();

        int maxMs = Math.max(3500, RemoteConfig.integer(this, "splash_ms", 1500) + 2500);
        ui.postDelayed(new Runnable() { @Override public void run() { hideSplash(); } }, Math.min(maxMs, 7000));
        NotifyJob.schedule(this);
    }

    /* ---------------- Barre d'état ---------------- */
    @SuppressWarnings("deprecation")
    private void applyStatusBar() {
        try {
            getWindow().getDecorView();
            int c = RemoteConfig.color(this, "status_bg", R.color.splash_bg);
            if (root != null) root.setBackgroundColor(c);
            boolean darkIcons = RemoteConfig.darkStatusIcons(this);
            if (Build.VERSION.SDK_INT < 35) {
                getWindow().setStatusBarColor(c);
                getWindow().setNavigationBarColor(c);
            }
            if (Build.VERSION.SDK_INT >= 30 && getWindow().getInsetsController() != null) {
                int m = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                getWindow().getInsetsController().setSystemBarsAppearance(darkIcons ? m : 0, m);
            } else if (Build.VERSION.SDK_INT >= 26) {
                View d = getWindow().getDecorView();
                int f = d.getSystemUiVisibility();
                f = darkIcons ? (f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
                              : (f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
                d.setSystemUiVisibility(f);
            }
        } catch (Throwable t) { CrashLog.save(this, t, "applyStatusBar"); }
    }

    /* ---------------- Plein écran + paysage ---------------- */
    @SuppressWarnings("deprecation")
    private void immersive(boolean on) {
        try {
            if (Build.VERSION.SDK_INT >= 30 && getWindow().getInsetsController() != null) {
                android.view.WindowInsetsController ic = getWindow().getInsetsController();
                if (on) {
                    ic.hide(WindowInsets.Type.systemBars());
                    ic.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                } else ic.show(WindowInsets.Type.systemBars());
            } else {
                View d = getWindow().getDecorView();
                d.setSystemUiVisibility(on ? (View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE) : 0);
                if (!on) applyStatusBar();
            }
            if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams lp = getWindow().getAttributes();
                lp.layoutInDisplayCutoutMode = on ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
                getWindow().setAttributes(lp);
            }
        } catch (Throwable t) { CrashLog.save(this, t, "immersive"); }
    }

    private void landscape(boolean on) {
        setRequestedOrientation(on ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        immersive(on);
        if (Build.VERSION.SDK_INT >= 35) root.requestApplyInsets();
    }

    private void showCustom(View v, WebChromeClient.CustomViewCallback cb) {
        if (customView != null) { cb.onCustomViewHidden(); return; }
        customView = v; customCb = cb;
        v.setBackgroundColor(Color.BLACK);
        root.addView(v, new FrameLayout.LayoutParams(-1, -1));
        landscape(true);
    }

    private void hideCustom() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        if (customCb != null) { try { customCb.onCustomViewHidden(); } catch (Exception ignored) { } }
        customCb = null;
        if (!jsLandscape) landscape(false);
    }

    /* ---------------- Splash : 5 modèles ---------------- */
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private Bitmap cachedBitmap(String name) {
        try {
            File f = new File(getFilesDir(), name);
            if (!f.exists() || f.length() < 100) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 1;
            BitmapFactory.Options b = new BitmapFactory.Options();
            b.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), b);
            int max = Math.max(b.outWidth, b.outHeight);
            while (max / o.inSampleSize > 2200) o.inSampleSize *= 2;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        } catch (Throwable t) { return null; }
    }

    private View buildSplash() {
        try { return buildSplashUnsafe(); } catch (Throwable t) {
            CrashLog.save(this, t, "splash");
            View v = new View(this);
            v.setBackgroundColor(RemoteConfig.color(this, "splash_bg", R.color.splash_bg));
            return v;
        }
    }

    private View buildSplashUnsafe() {
        int style = RemoteConfig.integer(this, "splash_style", 1);
        int bg = RemoteConfig.color(this, "splash_bg", R.color.splash_bg);
        int bg2 = RemoteConfig.color(this, "splash_bg2", R.color.brand);
        int accent = RemoteConfig.color(this, "splash_accent", R.color.notif_color);
        int tc = RemoteConfig.color(this, "splash_text_color", R.color.splash_text);
        Bitmap photo = style == 5 ? cachedBitmap(RemoteConfig.SPLASH_IMAGE_FILE) : null;
        if (style == 5 && photo == null) style = 2;
        Bitmap remoteLogo = cachedBitmap(RemoteConfig.SPLASH_LOGO_FILE);

        FrameLayout f = new FrameLayout(this);
        if (style == 2) {
            f.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{bg2, bg, bg}));
        } else if (style == 4) {
            GradientDrawable g = new GradientDrawable();
            g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            g.setGradientRadius(dp(340));
            g.setGradientCenter(0.5f, 0.42f);
            g.setColors(new int[]{blend(accent, bg, 0.32f), bg});
            f.setBackground(g);
        } else {
            f.setBackgroundColor(bg);
        }
        // Modèl 5 « Image seule »: sèlman imaj la (pa gen logo, pa gen tèks, pa gen vwal nwa)
        final boolean plain = style == 5 && RemoteConfig.flag(this, "splash_plain");
        if (style == 5) {
            ImageView ph = new ImageView(this);
            ph.setImageBitmap(photo);
            ph.setScaleType(ImageView.ScaleType.CENTER_CROP);
            f.addView(ph, new FrameLayout.LayoutParams(-1, -1));
            ph.setScaleX(1.04f); ph.setScaleY(1.04f);
            if (plain) { ph.animate().scaleX(1f).scaleY(1f).setDuration(1800).setInterpolator(new AccelerateDecelerateInterpolator()).start(); return f; }
            View shade = new View(this);
            shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x00000000, 0x33000000, 0xD9000000}));
            f.addView(shade, new FrameLayout.LayoutParams(-1, -1));
            ph.setScaleX(1.08f); ph.setScaleY(1.08f);
            ph.animate().scaleX(1f).scaleY(1f).setDuration(2200).setInterpolator(new AccelerateDecelerateInterpolator()).start();
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams colLp = new FrameLayout.LayoutParams(-1, -2, style == 5 ? Gravity.BOTTOM : Gravity.CENTER);
        if (style == 5) colLp.bottomMargin = dp(96);
        f.addView(col, colLp);

        ImageView logo = new ImageView(this);
        if (remoteLogo != null) logo.setImageBitmap(remoteLogo); else logo.setImageResource(R.drawable.splash_logo);
        logo.setAdjustViewBounds(true);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        View logoView = logo;
        if (style == 1) {
            FrameLayout card = new FrameLayout(this);
            GradientDrawable cg = new GradientDrawable();
            cg.setColor(Color.WHITE);
            cg.setCornerRadius(dp(30));
            card.setBackground(cg);
            card.setPadding(dp(18), dp(18), dp(18), dp(18));
            if (Build.VERSION.SDK_INT >= 21) card.setElevation(dp(10));
            card.addView(logo, new FrameLayout.LayoutParams(dp(112), dp(112), Gravity.CENTER));
            logoView = card;
            col.addView(card, new LinearLayout.LayoutParams(-2, -2));
        } else {
            int w = style == 5 ? 150 : 170;
            col.addView(logo, new LinearLayout.LayoutParams(dp(w), dp(w)));
        }

        TextView tag = new TextView(this);
        tag.setText(RemoteConfig.text(this, "splash_text", getString(R.string.splash_text)));
        tag.setTextColor(tc);
        tag.setAlpha(0.78f);
        tag.setTextSize(14);
        tag.setGravity(Gravity.CENTER);
        tag.setPadding(dp(24), 0, dp(24), 0);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(-1, -2);
        lp2.topMargin = dp(style == 1 ? 24 : 14);
        col.addView(tag, lp2);

        if (style == 2) col.addView(dots(tc), lpTop(dp(26)));
        if (style == 3) {
            FrameLayout track = new FrameLayout(this);
            GradientDrawable tg = new GradientDrawable(); tg.setColor(0x2EFFFFFF); tg.setCornerRadius(dp(3));
            track.setBackground(tg);
            final View bar = new View(this);
            GradientDrawable bgd = new GradientDrawable(); bgd.setColor(accent); bgd.setCornerRadius(dp(3));
            bar.setBackground(bgd);
            track.addView(bar, new FrameLayout.LayoutParams(dp(70), -1));
            FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(dp(180), dp(4), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            tl.bottomMargin = dp(90);
            f.addView(track, tl);
            loopBar(bar, dp(180), dp(70));
        }
        if (style == 4) {
            LinearLayout live = new LinearLayout(this);
            live.setOrientation(LinearLayout.HORIZONTAL);
            live.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable pg = new GradientDrawable(); pg.setColor(accent); pg.setCornerRadius(dp(20));
            live.setBackground(pg);
            live.setPadding(dp(12), dp(6), dp(14), dp(6));
            View dot = new View(this);
            GradientDrawable dg = new GradientDrawable(); dg.setShape(GradientDrawable.OVAL); dg.setColor(Color.WHITE);
            dot.setBackground(dg);
            live.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));
            TextView lt = new TextView(this);
            lt.setText(RemoteConfig.text(this, "splash_live", "EN DIRECT"));
            lt.setTextColor(Color.WHITE);
            lt.setTextSize(12);
            lt.setTypeface(Typeface.DEFAULT_BOLD);
            lt.setLetterSpacing(0.12f);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, -2); ll.leftMargin = dp(7);
            live.addView(lt, ll);
            FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            pl.topMargin = dp(110);
            f.addView(live, pl);
            pulse(dot);
            live.setAlpha(0f); live.animate().alpha(1f).setStartDelay(250).setDuration(500).start();
        }

        logoView.setScaleX(0.82f); logoView.setScaleY(0.82f); logoView.setAlpha(0f);
        logoView.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(650).setInterpolator(new AccelerateDecelerateInterpolator()).start();
        tag.setTranslationY(dp(10)); tag.setAlpha(0f);
        tag.animate().translationY(0).alpha(0.78f).setStartDelay(220).setDuration(550).start();
        return f;
    }

    private LinearLayout.LayoutParams lpTop(int top) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2); l.topMargin = top; return l; }

    private int blend(int a, int b, float t) {
        return Color.rgb(Math.round(Color.red(a) * t + Color.red(b) * (1 - t)), Math.round(Color.green(a) * t + Color.green(b) * (1 - t)), Math.round(Color.blue(a) * t + Color.blue(b) * (1 - t)));
    }

    private View dots(int color) {
        LinearLayout d = new LinearLayout(this);
        d.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final View v = new View(this);
            GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(color);
            v.setBackground(g);
            v.setAlpha(0.3f);
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(dp(8), dp(8)); l.leftMargin = dp(4); l.rightMargin = dp(4);
            d.addView(v, l);
            final int delay = i * 180;
            ui.postDelayed(new Runnable() { @Override public void run() { bounce(v); } }, delay);
        }
        return d;
    }

    private void bounce(final View v) {
        if (splashDone) return;
        v.animate().alpha(1f).translationY(-dp(4)).setDuration(300).withEndAction(new Runnable() {
            @Override public void run() { v.animate().alpha(0.3f).translationY(0).setDuration(300).withEndAction(new Runnable() { @Override public void run() { ui.postDelayed(new Runnable() { @Override public void run() { bounce(v); } }, 300); } }).start(); }
        }).start();
    }

    private void pulse(final View v) {
        if (splashDone) return;
        v.animate().alpha(0.2f).setDuration(500).withEndAction(new Runnable() {
            @Override public void run() { v.animate().alpha(1f).setDuration(500).withEndAction(new Runnable() { @Override public void run() { pulse(v); } }).start(); }
        }).start();
    }

    private void loopBar(final View bar, final int track, final int w) {
        if (splashDone) return;
        bar.setTranslationX(-w);
        bar.animate().translationX(track).setDuration(1300).setInterpolator(new LinearInterpolator()).withEndAction(new Runnable() {
            @Override public void run() { loopBar(bar, track, w); }
        }).start();
    }

    private void hideSplash() {
        if (splashDone) return;
        splashDone = true;
        splash.animate().alpha(0f).setDuration(380).withEndAction(new Runnable() {
            @Override public void run() { splash.setVisibility(View.GONE); if (splash.getParent() != null) ((ViewGroup) splash.getParent()).removeView(splash); }
        }).start();
    }

    /* ---------------- Hors-ligne ---------------- */
    private WebView buildOffline() {
        WebView w = new WebView(this);
        w.setBackgroundColor(RemoteConfig.color(this, "brand", R.color.brand));
        w.getSettings().setJavaScriptEnabled(true);
        w.getSettings().setAllowContentAccess(false);
        w.getSettings().setAllowFileAccessFromFileURLs(false);
        w.getSettings().setAllowUniversalAccessFromFileURLs(false);
        w.addJavascriptInterface(new OfflineBridge(), "ZoOffline");
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        return w;
    }

    private String hex(int color) { return String.format("%%23%06X", 0xFFFFFF & color); }

    private void showOffline() {
        if (offline.getVisibility() == View.VISIBLE) return;
        offline.loadUrl("file:///android_asset/offline.html?lang=fr&brand=" + hex(RemoteConfig.color(this, "brand", R.color.brand))
                + "&accent=" + hex(RemoteConfig.color(this, "notif_color", R.color.notif_color)) + "&name=" + Uri.encode(getString(R.string.app_name)));
        offline.setAlpha(0f);
        offline.setVisibility(View.VISIBLE);
        offline.animate().alpha(1f).setDuration(250).start();
        hideSplash();
    }

    private void retryOnline() {
        if (offline.getVisibility() != View.VISIBLE) return;
        offline.animate().cancel();
        offline.setVisibility(View.GONE);
        String u = web.getUrl();
        if (u == null || u.startsWith("about:") || u.startsWith("data:")) web.loadUrl(Api.base(this) + getString(R.string.start_path));
        else web.reload();
    }

    private void watchNetwork() {
        if (Build.VERSION.SDK_INT < 24) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            netCb = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) {
                    ui.postDelayed(new Runnable() { @Override public void run() {
                        if (offline.getVisibility() == View.VISIBLE) offline.evaluateJavascript("window.zoBack&&zoBack()", null);
                    } }, 600);
                }
            };
            cm.registerDefaultNetworkCallback(netCb);
        } catch (Exception ignored) { }
    }

    /* ---------------- Sécurité des liens ---------------- */
    /** "open_url" accepté seulement si créé par nos propres notifications (signature HMAC avec la clé secrète de l'appareil). */
    private String trustedOpenUrl(Intent in) {
        if (in == null) return null;
        String url, sig;
        try { url = in.getStringExtra("open_url"); sig = in.getStringExtra("open_sig"); } catch (Exception e) { return null; }
        if (url == null || url.isEmpty() || sig == null || sig.isEmpty()) return null;
        String want = Notifier.sign(this, url);
        if (want.isEmpty() || !java.security.MessageDigest.isEqual(want.getBytes(), sig.getBytes())) return null;
        return isOwnUrl(resolve(url, null)) ? url : null;
    }

    /** Vrai seulement pour https://<domaine PèpTV>/... */
    boolean isOwnUrl(String u) {
        if (u == null) return false;
        try {
            Uri a = Uri.parse(u), b = Uri.parse(Api.base(this));
            if (!"https".equalsIgnoreCase(a.getScheme())) return false;
            if (a.getHost() == null || !a.getHost().equalsIgnoreCase(b.getHost())) return false;
            if (a.getPort() != b.getPort()) return false;
            if (a.getUserInfo() != null) return false;
            String bp = b.getPath() == null ? "" : b.getPath();
            String ap = a.getPath() == null ? "" : a.getPath();
            return bp.isEmpty() || bp.equals("/") || ap.startsWith(bp.endsWith("/") ? bp : bp + "/") || ap.equals(bp);
        } catch (Exception e) { return false; }
    }

    String resolve(String url, String fallback) {
        if (url == null || url.isEmpty()) return fallback;
        String r;
        if (url.startsWith("https://")) r = url;
        else if (url.matches("^[A-Za-z][A-Za-z0-9+.-]*:.*")) return fallback;
        else if (url.startsWith("//")) return fallback;
        else r = Api.base(this) + "/" + (url.startsWith("/") ? url.substring(1) : url);
        return isOwnUrl(r) ? r : fallback;
    }

    /** Ouvre un lien venant d'une notification OneSignal (data.open), seulement s'il appartient au site. */
    void openFromPush(final String url) {
        ui.post(new Runnable() { @Override public void run() {
            String r = resolve(url, null);
            if (r != null && web != null) web.loadUrl(r);
        } });
    }

    /* ---------------- WebView ---------------- */
    private void setupWeb() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setGeolocationEnabled(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);   // certains flux HLS/radio sont encore en http
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setOffscreenPreRaster(true);
        s.setUserAgentString(s.getUserAgentString() + " PepTVApp/" + BuildConfigHelper.version(this));
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);
        web.addJavascriptInterface(new Bridge(), "PepApp");

        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                if (!req.isForMainFrame()) return false;
                return handleUrl(req.getUrl());
            }
            @Override public void onPageFinished(WebView view, String url) {
                CookieManager.getInstance().flush();
                long min = RemoteConfig.integer(MainActivity.this, "splash_ms", getResources().getInteger(R.integer.splash_ms));
                ui.postDelayed(new Runnable() { @Override public void run() { hideSplash(); } }, Math.max(300, Math.min(5000, min)));
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) showOffline();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            /** Plein écran vidéo (bouton du lecteur, YouTube, iframe) → paysage automatique. */
            @Override public void onShowCustomView(View view, CustomViewCallback callback) { showCustom(view, callback); }
            @Override public void onHideCustomView() { hideCustom(); }
            @Override public Bitmap getDefaultVideoPoster() { return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); }

            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("image/*");
                try { startActivityForResult(Intent.createChooser(i, null), REQ_FILE); }
                catch (ActivityNotFoundException e) { fileCb = null; return false; }
                return true;
            }
        });
    }

    /** true = lien géré hors de la WebView (WhatsApp, Play Store, autres sites...). */
    private boolean handleUrl(Uri u) {
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase();
        boolean own = isOwnUrl(u.toString());
        boolean external = !(scheme.equals("http") || scheme.equals("https")) || !own;
        if (!external) return false;
        try {
            if (scheme.equals("intent") || scheme.equals("javascript") || scheme.equals("file") || scheme.equals("content")) return true;
            Intent i = new Intent(Intent.ACTION_VIEW, u);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception ignored) { }
        return true;
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_FILE && fileCb != null) {
            Uri[] result = null;
            if (res == RESULT_OK && data != null && data.getData() != null) result = new Uri[]{data.getData()};
            fileCb.onReceiveValue(result);
            fileCb = null;
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String open = trustedOpenUrl(intent);
        if (open == null) open = PepApplication.takePendingOpen();
        if (open != null) web.loadUrl(resolve(open, Api.base(this)));
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }

    @Override
    protected void onResume() {
        super.onResume();
        current = this;
        wasInPip = false;
        web.onResume();
        String p = PepApplication.takePendingOpen();
        if (p != null) openFromPush(p);
        ui.removeCallbacks(fgPoll);
        ui.post(fgPoll);
        // Rafraîchir la page de la TV/radio en revenant : le lecteur se resynchronise tout seul.
        web.evaluateJavascript("window.dispatchEvent(new Event('pt:resume'))", null);
    }

    private final Runnable fgPoll = new Runnable() {
        @Override public void run() {
            if (!Prefs.token(MainActivity.this).isEmpty()) {
                new Thread(new Runnable() { @Override public void run() { Api.poll(getApplicationContext()); } }).start();
            }
            ui.postDelayed(this, Math.max(15, Prefs.interval(MainActivity.this)) * 1000L);
        }
    };

    @Override
    protected void onPause() {
        ui.removeCallbacks(fgPoll);
        CookieManager.getInstance().flush();
        // La radio continue en arrière-plan : on ne met pas la WebView en pause si un média joue.
        web.evaluateJavascript("(function(){if(window.ptMediaPlaying)return ptMediaPlaying()?'1':'0';var m=[].slice.call(document.querySelectorAll('audio,video'));return m.some(function(x){return !x.paused})?'1':'0'})()", new ValueCallback<String>() {
            @Override public void onReceiveValue(String v) { if (v == null || !v.contains("1")) { try { web.onPause(); } catch (Exception ignored) { } } }
        });
        super.onPause();
    }

    /* ---------- Picture-in-Picture: kite aplikasyon an pandan TV a ap jwe → ti fenèt flotant ---------- */
    private PictureInPictureParams pipParams(boolean auto) {
        PictureInPictureParams.Builder b = new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9));
        if (Build.VERSION.SDK_INT >= 31) { b.setAutoEnterEnabled(auto); b.setSeamlessResizeEnabled(true); }
        return b.build();
    }

    private boolean pipSupported() {
        return Build.VERSION.SDK_INT >= 26 && getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }

    void updatePip(boolean playing) {
        tvPlaying = playing;
        if (!pipSupported()) return;
        try { setPictureInPictureParams(pipParams(playing)); } catch (Exception ignored) { }
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        // Android 12+ antre poukont li (setAutoEnterEnabled); Android 8–11 nou mande l isit la.
        if (tvPlaying && pipSupported() && Build.VERSION.SDK_INT < 31 && !isInPictureInPictureMode()) {
            try { enterPictureInPictureMode(pipParams(false)); } catch (Exception ignored) { }
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPip, Configuration cfg) {
        super.onPictureInPictureModeChanged(inPip, cfg);
        if (inPip) wasInPip = true;
        web.evaluateJavascript("window.ptPip&&ptPip(" + inPip + ")", null);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Moun nan fèmen ti fenèt PiP la → kanpe videyo a (radyo a menm kontinye an aryè-plan nòmalman).
        if (wasInPip && !(Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode())) {
            wasInPip = false;
            web.evaluateJavascript("(function(){document.querySelectorAll('video').forEach(function(v){v.pause()});window.ptPip&&ptPip(false)})()", null);
        }
    }

    @Override
    protected void onDestroy() {
        if (isFinishing()) PlaybackService.stop(getApplicationContext());
        if (current == this) current = null;
        try {
            if (netCb != null && Build.VERSION.SDK_INT >= 24) ((ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCb);
        } catch (Exception ignored) { }
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() { handleBack(); }

    private void handleBack() {
        if (customView != null) { hideCustom(); return; }
        if (offline.getVisibility() == View.VISIBLE) { finish(); return; }
        web.evaluateJavascript("(function(){try{if(document.fullscreenElement){document.exitFullscreen();return 'closed'}var f=document.querySelector('.fs-fake');if(f&&window.ptExitFake){ptExitFake();return 'closed'}if(window.ptBack&&window.ptBack())return 'closed'}catch(e){}return ''})()", new ValueCallback<String>() {
            @Override public void onReceiveValue(String v) {
                if (v != null && v.contains("closed")) return;
                if (web.canGoBack()) web.goBack(); else moveTaskToBack(true);
            }
        });
    }

    private void askNotifPermission() {
        if (PepApplication.oneSignalOn()) { PepApplication.requestPushPermission(); return; }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }
    }

    private class OfflineBridge {
        @JavascriptInterface
        public void retry() { ui.post(new Runnable() { @Override public void run() { retryOnline(); } }); }
    }

    /** Fonctions appelées par le site : window.PepApp.* */
    private class Bridge {
        @JavascriptInterface
        public void setToken(final String token) {
            if (token == null || token.length() < 20) return;
            if (token.equals(Prefs.token(MainActivity.this))) return;
            Prefs.setToken(MainActivity.this, token);
            ui.post(new Runnable() {
                @Override public void run() {
                    askNotifPermission();
                    NotifyJob.schedule(MainActivity.this);
                    new Thread(new Runnable() { @Override public void run() { Api.poll(getApplicationContext()); } }).start();
                }
            });
        }

        @JavascriptInterface
        public void clearToken() {
            Prefs.setToken(MainActivity.this, "");
            Prefs.setUser(MainActivity.this, "");
            ui.post(new Runnable() { @Override public void run() { PepApplication.oneSignalLogout(); } });
        }

        /** Compte connecté ("" = invité) : relie OneSignal à ce compte (ciblage par utilisateur). */
        @JavascriptInterface
        public void setUser(final String uid) {
            final String id = uid == null ? "" : uid.replaceAll("[^0-9]", "");
            if (id.equals(Prefs.user(MainActivity.this))) return;
            Prefs.setUser(MainActivity.this, id);
            ui.post(new Runnable() { @Override public void run() { if (id.isEmpty()) PepApplication.oneSignalLogout(); else PepApplication.oneSignalLogin(id); } });
        }

        @JavascriptInterface
        public String hasToken() { return Prefs.token(MainActivity.this).isEmpty() ? "0" : "1"; }

        @JavascriptInterface
        public String version() { return BuildConfigHelper.version(MainActivity.this); }

        /** Toggle « Notifications » nan paj Kont lan. */
        @JavascriptInterface
        public void setPush(final boolean on) {
            Prefs.setPushOn(MainActivity.this, on);
            ui.post(new Runnable() { @Override public void run() { PepApplication.applyPush(getApplicationContext()); if (on) askNotifPermission(); } });
        }

        @JavascriptInterface
        public String pushOn() { return Prefs.pushOn(MainActivity.this) ? "1" : "0"; }

        /** Anrejistreman radyo: sove fichye a nan Téléchargements/PepTV (an moso base64). */
        @JavascriptInterface
        public String saveStart(String name, String mime) { return FileSaver.start(getApplicationContext(), name, mime); }

        @JavascriptInterface
        public boolean saveChunk(String id, String b64) { return FileSaver.chunk(id, b64); }

        @JavascriptInterface
        public String saveEnd(String id) {
            final String where = FileSaver.end(getApplicationContext(), id);
            ui.post(new Runnable() { @Override public void run() {
                Toast.makeText(MainActivity.this, where.isEmpty() ? "Enregistrement impossible" : "Enregistré : " + where, Toast.LENGTH_LONG).show();
            } });
            return where;
        }

        @JavascriptInterface
        public void requestNotifications() { ui.post(new Runnable() { @Override public void run() { askNotifPermission(); } }); }

        /** Radyo (oswa TV) ap jwe → sèvis lekti a kenbe aplikasyon an vivan an aryè-plan. */
        @JavascriptInterface
        public void setAudio(final boolean on, final String title) {
            ui.post(new Runnable() { @Override public void run() {
                if (on) PlaybackService.start(getApplicationContext(), title); else PlaybackService.stop(getApplicationContext());
            } });
        }

        /** Lektè TV a ap jwe / kanpe → otorize PiP lè moun nan kite aplikasyon an. */
        @JavascriptInterface
        public void setPlaying(final boolean on) { ui.post(new Runnable() { @Override public void run() { updatePip(on); } }); }

        /** Lecteur en plein écran "simulé" (iframe sans API plein écran) → paysage aussi. */
        @JavascriptInterface
        public void setLandscape(final boolean on) {
            ui.post(new Runnable() { @Override public void run() {
                jsLandscape = on;
                if (customView == null) landscape(on);
            } });
        }
    }
}
