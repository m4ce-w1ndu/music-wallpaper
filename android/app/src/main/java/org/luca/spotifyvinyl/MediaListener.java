package org.luca.spotifyvinyl;

import android.service.notification.NotificationListenerService;

/**
 * Non legge le notifiche: esiste solo perché Android concede l'elenco delle
 * sessioni multimediali attive (Spotify) alle app con "accesso alle notifiche".
 */
public class MediaListener extends NotificationListenerService {}
