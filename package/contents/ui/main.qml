import QtQuick
import QtQuick.Window
import QtWebEngine
import org.kde.plasma.plasmoid
import org.kde.taskmanager as TaskManager

WallpaperItem {
    id: root

    // Pagina servita dal servizio helper (spotify-earth-wallpaper.service)
    readonly property url pageUrl: "http://127.0.0.1:8765/"

    Rectangle {
        anchors.fill: parent
        color: "black"
    }

    WebEngineView {
        id: web
        anchors.fill: parent
        backgroundColor: "black"
        url: root.pageUrl
        settings.showScrollBars: false
        settings.focusOnNavigationEnabled: false
        settings.playbackRequiresUserGesture: false
        visible: loadProgress === 100 && !root.paused

        onLoadingChanged: function(request) {
            if (request.status === WebEngineView.LoadFailedStatus)
                retry.restart()
            else if (request.status === WebEngineView.LoadSucceededStatus)
                hook.restart()
        }
        onRenderProcessTerminated: retry.restart()
        onContextMenuRequested: function(request) { request.accepted = true }
    }

    // L'helper potrebbe partire dopo plasmashell: riprova finché non risponde
    Timer {
        id: retry
        interval: 3000
        onTriggered: web.url = root.pageUrl + "?r=" + Date.now()
    }

    // --------------------------------------------------------------- pausa --
    // Se una finestra massimizzata o a schermo intero copre il desktop, lo
    // sfondo non si vede: la pagina viene nascosta e "congelata" (niente JS,
    // niente disegno) e riparte quando torni al desktop.
    TaskManager.VirtualDesktopInfo { id: desktopInfo }
    TaskManager.ActivityInfo { id: activityInfo }
    TaskManager.TasksModel {
        id: tasks
        groupMode: TaskManager.TasksModel.GroupDisabled
        filterByVirtualDesktop: true
        filterByActivity: true
        filterMinimized: true
        virtualDesktop: desktopInfo.currentDesktop
        activity: activityInfo.currentActivity
    }
    Instantiator {
        id: windows
        model: tasks
        delegate: QtObject {
            readonly property bool covers: model.IsMaximized === true || model.IsFullScreen === true
            onCoversChanged: root.recount()
        }
        onObjectAdded: root.recount()
        onObjectRemoved: root.recount()
    }

    property bool covered: false
    property bool paused: false

    function recount() {
        let c = false;
        for (let i = 0; i < windows.count; i++) {
            const o = windows.objectAt(i);
            if (o && o.covers) { c = true; break; }
        }
        root.covered = c;
    }
    // piccolo ritardo: niente pause/ripartenze per un massimizza-e-subito-riduci
    // (solo per mettere in pausa: al ritorno sul desktop si riparte subito)
    onCoveredChanged: {
        if (covered) pauseDelay.restart();
        else { pauseDelay.stop(); paused = false; }
    }
    Timer {
        id: pauseDelay
        interval: 800
        onTriggered: root.paused = root.covered
    }
    onPausedChanged: {
        if (paused) {
            // chiude la connessione agli eventi, poi nasconde (visible segue
            // "paused") e congela
            web.runJavaScript("window.sewPause && window.sewPause(true)", () => {
                if (root.paused) web.lifecycleState = WebEngineView.LifecycleState.Frozen;
            });
        } else {
            web.lifecycleState = WebEngineView.LifecycleState.Active;
            web.runJavaScript("window.sewPause && window.sewPause(false)");
        }
        for (const k in root.hotspots) root.hotspots[k].visible = !paused;
        if (paused) hook.stop(); else hook.restart();
    }

    // ---------------------------------------------------------------- clic --
    // Lo sfondo sta sotto i livelli del desktop (widget/icone), che si prendono
    // i clic. Mettiamo aree cliccabili invisibili sopra i pulsanti della pagina,
    // nel livello più alto della finestra; il resto del desktop resta com'è.
    property var hotspots: ({})

    Component {
        id: hotspotComponent
        MouseArea {
            property string cmd
            z: 100000
            hoverEnabled: true
            cursorShape: Qt.PointingHandCursor
            acceptedButtons: Qt.LeftButton
            onClicked: web.runJavaScript(`window.sewCmd && window.sewCmd(${JSON.stringify(cmd)})`)
            onContainsMouseChanged: web.runJavaScript(
                `window.sewHoverCmd && window.sewHoverCmd(${JSON.stringify(containsMouse ? cmd : "")})`)
        }
    }

    function syncHotspots(rects) {
        const top = root.Window.contentItem;
        if (!top || !rects) return;
        for (const r of rects) {
            let h = root.hotspots[r.cmd];
            if (!h || h.parent !== top) {
                h = hotspotComponent.createObject(top, { cmd: r.cmd });
                root.hotspots[r.cmd] = h;
            }
            const p = web.mapToItem(top, r.x, r.y);
            h.x = p.x; h.y = p.y; h.width = r.w; h.height = r.h;
            h.visible = web.visible && root.visible;
        }
    }

    Timer {
        id: hook
        interval: 1500
        repeat: true
        triggeredOnStart: true
        onTriggered: web.runJavaScript("window.sewRects ? window.sewRects() : null", root.syncHotspots)
    }

    Component.onDestruction: {
        hook.stop();
        for (const k in root.hotspots) root.hotspots[k].destroy();
    }
}
