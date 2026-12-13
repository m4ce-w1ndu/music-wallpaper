package org.luca.spotifyvinyl;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Schermata invisibile per far partire un brano già ascoltato: apre il link del brano
 * in Spotify (che lo fa partire solo se la sua schermata va davanti) e dopo un attimo
 * torna alla Home. Serve perché uno sfondo può aprire app solo nell'istante del tocco,
 * mentre un'app che ha appena aperto una sua schermata ha qualche secondo di tolleranza.
 */
public final class JumpActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, getIntent().getData())
                    .setPackage(Media.SPOTIFY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) { Log.w(Media.TAG, "apertura in Spotify: " + e); finish(); return; }
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception e) { Log.w(Media.TAG, "ritorno alla Home: " + e); }
            finish();
            overridePendingTransition(0, 0);
        }, 1200);
    }
}
