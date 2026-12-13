package org.luca.spotifyvinyl;

import android.Manifest;
import android.app.Activity;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Schermata iniziale: i tre passi per far funzionare lo sfondo. */
public class SetupActivity extends Activity {
    private TextView s1, s2;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        float d = getResources().getDisplayMetrics().density;
        int pad = (int) (24 * d);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, (int) (48 * d), pad, pad);
        col.setBackgroundColor(Color.BLACK);

        TextView title = new TextView(this);
        title.setText("Spotify Vinyl");
        title.setTextSize(30);
        title.setTypeface(Typeface.createFromAsset(getAssets(), "fonts/archivo-black.ttf"));
        title.setTextColor(0xffeef2f7);
        col.addView(title);
        TextView sub = text("Sfondo animato collegato a Spotify: stelle, nebbia e temporali, visualizzatore, testi sincronizzati e vinile.", 14, 0x99eef2f7);
        sub.setPadding(0, (int) (6 * d), 0, (int) (24 * d));
        col.addView(sub);

        s1 = step(col, "1 · Accesso alle notifiche",
                "Serve per sapere cosa suona Spotify (e per play/pausa toccando il vinile). L'app non legge le notifiche.\n" +
                "Se l'interruttore è grigio (\"impostazione limitata\"): Info app → ⋮ in alto a destra → " +
                "\"Consenti impostazioni limitate\", poi riprova.",
                "Apri impostazioni", v -> {
                    Intent i;
                    if (Build.VERSION.SDK_INT >= 30) {
                        i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS);
                        i.putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                new ComponentName(this, MediaListener.class).flattenToString());
                    } else i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
                    try { startActivity(i); } catch (Exception e) { startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }
                }, d);
        addLink(col, "Info app (impostazioni limitate)", v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()))), d);

        s2 = step(col, "2 · Microfono",
                "Serve solo al visualizzatore: Android dà lo spettro dell'audio in uscita solo con questo permesso. " +
                "Non registra niente e non usa il microfono.",
                "Consenti", v -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1), d);

        step(col, "3 · Imposta come sfondo",
                "Scegli \"Schermata Home e di blocco\". Dalla schermata Home: tocca il vinile per play/pausa, il prossimo brano per saltare, uno già ascoltato per rimetterlo.",
                "Imposta sfondo", v -> {
                    Intent i = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
                    i.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, new ComponentName(this, VinylWallpaper.class));
                    try { startActivity(i); } catch (Exception e) { startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)); }
                }, d);

        TextView ver = text("Versione " + versionName(), 12, 0x55eef2f7);
        ver.setPadding(0, (int) (24 * d), 0, 0);
        col.addView(ver);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.BLACK);
        sv.addView(col);
        setContentView(sv);
    }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    @Override protected void onResume() {
        super.onResume();
        boolean notif = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners") != null &&
                Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners").contains(getPackageName());
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        s1.setText(notif ? "✓ concesso" : "da concedere");
        s1.setTextColor(notif ? 0xff8fe3a8 : 0xffffb48c);
        s2.setText(mic ? "✓ concesso" : "da concedere");
        s2.setTextColor(mic ? 0xff8fe3a8 : 0xffffb48c);
    }

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        return t;
    }

    private TextView step(LinearLayout col, String head, String body, String action, View.OnClickListener l, float d) {
        TextView h = text(head, 18, 0xffeef2f7);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, (int) (18 * d), 0, (int) (4 * d));
        col.addView(h);
        TextView st = text("", 13, 0x99eef2f7);
        col.addView(st);
        TextView bd = text(body, 14, 0xaaeef2f7);
        bd.setPadding(0, (int) (4 * d), 0, (int) (8 * d));
        col.addView(bd);
        Button b = new Button(this);
        b.setText(action);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.START;
        col.addView(b, lp);
        return st;
    }

    private void addLink(LinearLayout col, String s, View.OnClickListener l, float d) {
        TextView t = text(s, 13, 0xff8fb8ff);
        t.setPadding(0, (int) (6 * d), 0, 0);
        t.setOnClickListener(l);
        col.addView(t);
    }
}
