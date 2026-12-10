import QtQuick
import QtQuick.Window
import QtWebEngine
import org.kde.plasma.plasmoid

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
        visible: loadProgress === 100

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

    // ---------------------------------------------------------------- clic --
    // Lo sfondo sta sotto i livelli del desktop (widget/icone), che si prendono
    // i clic. Mettiamo aree cliccabili invisibili sopra i pulsanti della pagina,
    // nel livello più alto della finestra; il resto del desktop resta com'è.
    property var hotspots: ({})

    function pageLog(msg) {
        web.runJavaScript(`window.sewLog && window.sewLog(${JSON.stringify(msg)})`);
    }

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
                root.pageLog("hotspot " + r.cmd + " @ " + Math.round(r.x) + "," + Math.round(r.y) + " in " + top);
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
