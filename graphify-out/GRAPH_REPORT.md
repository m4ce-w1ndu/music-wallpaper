# Graph Report - spotify-earth-wallpaper  (2026-12-10)

## Corpus Check
- Corpus is ~35,890 words - fits in a single context window. You may not need a graph.

## Summary
- 2266 nodes · 3792 edges · 156 communities (50 shown, 106 thin omitted)
- Extraction: 96% EXTRACTED · 4% INFERRED · 0% AMBIGUOUS · INFERRED: 146 edges (avg confidence: 0.85)
- Token cost: 5,728 input · 1,945 output

## Community Hubs (Navigation)
- three.js Internals 0
- three.js Internals 1
- three.js Internals 2
- three.js Internals 3
- three.js Internals 4
- three.js Internals 5
- three.js Internals 6
- three.js Internals 7
- three.js Internals 8
- three.js Internals 9
- three.js Internals 10
- Page Scene and Rendering
- three.js Internals 12
- Helper Server and Services
- three.js Internals 14
- three.js Internals 15
- three.js Internals 16
- three.js Internals 17
- three.js Internals 18
- three.js Internals 19
- three.js Internals 20
- three.js Internals 21
- Release Workflow
- three.js Internals 23
- three.js Internals 24
- three.js Internals 25
- three.js Internals 26
- three.js Internals 27
- three.js Internals 28
- three.js Internals 29
- three.js Internals 30
- MPRIS Player Tracking
- three.js Internals 32
- three.js Internals 33
- three.js Internals 34
- three.js Internals 35
- three.js Internals 36
- three.js Internals 37
- three.js Internals 38
- three.js Internals 39
- three.js Internals 40
- three.js Internals 41
- HTTP Handler and Spotify Auth
- three.js Internals 43
- three.js Internals 44
- three.js Internals 45
- three.js Internals 46
- three.js Internals 47
- three.js Internals 48
- three.js Internals 49
- three.js Internals 50
- three.js Internals 51
- LRCLIB Lyrics Lookup
- three.js Internals 53
- three.js Internals 54
- three.js Internals 55
- three.js Internals 56
- three.js Internals 57
- three.js Internals 58
- three.js Internals 59
- three.js Internals 60
- three.js Internals 61
- three.js Internals 62
- three.js Internals 63
- three.js Internals 64
- three.js Internals 65
- three.js Internals 66
- three.js Internals 67
- Fog and Storm Effect
- Now Playing UI
- three.js Internals 70
- three.js Internals 71
- three.js Internals 72
- three.js Internals 73
- three.js Internals 74
- three.js Internals 75
- three.js Internals 76
- three.js Internals 77
- Lyrics and Visualizer Drawing
- three.js Internals 79
- three.js Internals 81
- three.js Internals 82
- three.js Internals 83
- three.js Internals 84
- three.js Internals 85
- three.js Internals 86
- three.js Internals 87
- Audio Routing and Loops
- three.js Internals 89
- three.js Internals 90
- three.js Internals 91
- three.js Internals 92
- three.js Internals 93
- three.js Internals 94
- three.js Internals 95
- Music Detection Rules
- SSE Event Hub
- three.js Internals 98
- three.js Internals 99
- three.js Internals 100
- three.js Internals 101
- three.js Internals 102
- three.js Internals 103
- three.js Internals 104
- three.js Internals 106
- three.js Internals 108
- three.js Internals 109
- three.js Internals 111
- three.js Internals 113
- three.js Internals 114
- three.js Internals 115
- Beat Detection
- three.js Internals 118
- three.js Internals 119
- three.js Internals 120
- three.js Internals 121
- three.js Internals 122
- three.js Internals 124
- three.js Internals 125
- three.js Internals 126
- three.js Internals 127
- three.js Internals 128
- three.js Internals 129
- three.js Internals 130
- three.js Internals 131
- three.js Internals 132
- three.js Internals 134
- three.js Internals 136
- three.js Internals 137
- three.js Internals 138
- three.js Internals 139
- Page and Plasma Plugin
- three.js Internals 146
- three.js Internals 147
- three.js Internals 148
- three.js Internals 150
- three.js Internals 151
- Installer Script
- Release Zip Script
- Project README

## God Nodes (most connected - your core abstractions)
1. `Ui` - 109 edges
2. `ti` - 91 edges
3. `ei` - 73 edges
4. `Nr` - 67 edges
5. `Kr` - 65 edges
6. `As` - 60 edges
7. `cs` - 54 edges
8. `cr` - 49 edges
9. `Oi` - 40 edges
10. `Ii` - 39 edges

## Surprising Connections (you probably didn't know these)
- `main()` --indirect_call--> `queue_loop()`  [INFERRED]
  helper/server.py → helper/server.py  _Bridges community 42 → community 88_
- `ml()` --indirect_call--> `hl()`  [INFERRED]
  helper/web/lib/three.module.min.js → helper/web/lib/three.module.min.js  _Bridges community 6 → community 65_
- `lyrics_for()` --calls--> `log()`  [EXTRACTED]
  helper/server.py → helper/server.py  _Bridges community 88 → community 52_
- `find_stream()` --calls--> `_base()`  [EXTRACTED]
  helper/server.py → helper/server.py  _Bridges community 96 → community 13_
- `queue_loop()` --calls--> `_base()`  [EXTRACTED]
  helper/server.py → helper/server.py  _Bridges community 96 → community 42_

## Import Cycles
- None detected.

## Hyperedges (group relationships)
- **Audio Processing Pipeline** — tool_parec, tool_cava, helper_server [EXTRACTED 1.00]
- **Frontend Rendering Engine** — helper_web_app, helper_web_beat, helper_web_smoke [INFERRED 0.85]

## Communities (156 total, 106 thin omitted)

### Community 0 - "three.js Internals 0"
Cohesion: 0.01
Nodes (161): _a, aa, ac, ah, ao, ar, bh, Bi (+153 more)

### Community 2 - "three.js Internals 2"
Cohesion: 0.06
Nodes (11): ad, bd, ed(), md(), Md, pd(), rd, sd (+3 more)

### Community 3 - "three.js Internals 3"
Cohesion: 0.05
Nodes (11): bi, ci(), Gd, o(), ia, kd, nc, ph (+3 more)

### Community 6 - "three.js Internals 6"
Cohesion: 0.06
Nodes (22): Fl, hl(), j(), q(), ma, Ma(), qs, xa() (+14 more)

### Community 8 - "three.js Internals 8"
Cohesion: 0.07
Nodes (9): Gl, jl, Ka, A(), C(), R(), ta, Wl (+1 more)

### Community 9 - "three.js Internals 9"
Cohesion: 0.08
Nodes (4): gm, np, Nr, uc

### Community 11 - "Page Scene and Rendering"
Cohesion: 0.07
Nodes (31): Open-Meteo, beatFx, camera, canvas, ctrlButtons, drawMeteors(), fmtDate, fmtTime (+23 more)

### Community 12 - "three.js Internals 12"
Cohesion: 0.07
Nodes (9): bc, cs, ds, fs, gs, hs, ms, ps (+1 more)

### Community 13 - "Helper Server and Services"
Cohesion: 0.07
Nodes (10): LRCLIB, Spotify Web API, _ancestors(), _bus_pid(), _comm(), find_stream(), systemd/spotify-earth-wallpaper.service, cava (+2 more)

### Community 18 - "three.js Internals 18"
Cohesion: 0.13
Nodes (7): Ai, Ha(), Oa, qa(), Ri, Va(), za()

### Community 21 - "three.js Internals 21"
Cohesion: 0.10
Nodes (6): Dm(), ec, nm, a(), o(), Xn()

### Community 22 - "Release Workflow"
Cohesion: 0.08
Nodes (24): concurrency, cancel-in-progress, group, GH_TOKEN, TAG, ZIP, jobs, release (+16 more)

### Community 25 - "three.js Internals 25"
Cohesion: 0.17
Nodes (23): Au(), bu(), Cu(), Du(), Eu(), fu(), gu(), Iu() (+15 more)

### Community 26 - "three.js Internals 26"
Cohesion: 0.13
Nodes (3): $n(), rs(), _s

### Community 29 - "three.js Internals 29"
Cohesion: 0.17
Nodes (22): Ao(), bo(), co(), Do(), fo(), go(), ho(), jo() (+14 more)

### Community 31 - "MPRIS Player Tracking"
Cohesion: 0.18
Nodes (3): _art_url(), _parse_line(), Players

### Community 35 - "three.js Internals 35"
Cohesion: 0.10
Nodes (14): ba(), Ga(), ii(), ja(), bt(), Rt(), ka(), kl() (+6 more)

### Community 36 - "three.js Internals 36"
Cohesion: 0.17
Nodes (4): dh, _h, Nh, zh

### Community 38 - "three.js Internals 38"
Cohesion: 0.23
Nodes (20): vl(), b(), D(), E(), f(), g(), I(), L() (+12 more)

### Community 42 - "HTTP Handler and Spotify Auth"
Cohesion: 0.19
Nodes (9): _access_token(), _client_id(), finish_login(), Handler, _item_info(), _load_token(), login_url(), queue_loop() (+1 more)

### Community 43 - "three.js Internals 43"
Cohesion: 0.12
Nodes (5): Am, Bm, dd, hh, wm

### Community 44 - "three.js Internals 44"
Cohesion: 0.13
Nodes (4): cd, ud, vc, xc()

### Community 45 - "three.js Internals 45"
Cohesion: 0.12
Nodes (8): el(), il, Ko, A(), nl(), $o, ol(), Qo

### Community 47 - "three.js Internals 47"
Cohesion: 0.12
Nodes (4): jd, lp, op, qd

### Community 50 - "three.js Internals 50"
Cohesion: 0.17
Nodes (5): e, n(), Vd, c(), zd

### Community 51 - "three.js Internals 51"
Cohesion: 0.14
Nodes (3): fl, mh, ts

### Community 52 - "LRCLIB Lyrics Lookup"
Cohesion: 0.16
Nodes (9): clean_track(), fetch_lyrics(), http_json(), lrclib_knows(), lrclib_search(), lyrics_for(), _norm(), parse_lrc() (+1 more)

### Community 55 - "three.js Internals 55"
Cohesion: 0.21
Nodes (7): Ft(), Jt(), kt(), Qt(), Xt(), Yt(), zt()

### Community 57 - "three.js Internals 57"
Cohesion: 0.19
Nodes (3): fd(), gd(), ld

### Community 58 - "three.js Internals 58"
Cohesion: 0.17
Nodes (4): ju, lu, ou, Tm

### Community 61 - "three.js Internals 61"
Cohesion: 0.17
Nodes (3): id, Mh, rc

### Community 65 - "three.js Internals 65"
Cohesion: 0.20
Nodes (10): cl(), dl(), gl(), ll(), ml(), rl(), ul(), yl() (+2 more)

### Community 67 - "three.js Internals 67"
Cohesion: 0.18
Nodes (7): Ea(), Fa(), li, pi, ra, ri, wi

### Community 68 - "Fog and Storm Effect"
Cohesion: 0.25
Nodes (7): COLORS, createSmoke(), cloudNear(), sparseX(), spawn(), startStorm(), step()

### Community 69 - "Now Playing UI"
Cohesion: 0.42
Nodes (10): connect(), cssUrl(), demo(), esc(), layoutMoon(), placeOnArc(), renderHistory(), renderNow() (+2 more)

### Community 71 - "three.js Internals 71"
Cohesion: 0.27
Nodes (7): ai(), fi(), c(), l(), o(), oi(), vi

### Community 72 - "three.js Internals 72"
Cohesion: 0.20
Nodes (5): as, Hn, nr, _p, ql

### Community 73 - "three.js Internals 73"
Cohesion: 0.20
Nodes (4): bind(), constructor(), getValue(), setValue()

### Community 74 - "three.js Internals 74"
Cohesion: 0.27
Nodes (3): bm, fm, xh

### Community 75 - "three.js Internals 75"
Cohesion: 0.22
Nodes (3): es, Mm, Zu

### Community 76 - "three.js Internals 76"
Cohesion: 0.20
Nodes (4): Mi(), Nc, Nd, yi

### Community 78 - "Lyrics and Visualizer Drawing"
Cohesion: 0.25
Nodes (9): buildLine(), currentLines(), drawViz(), fallbackFor(), fitLine(), frame(), position(), updateLyrics() (+1 more)

### Community 81 - "three.js Internals 81"
Cohesion: 0.25
Nodes (5): s(), r(), i(), pp, si()

### Community 82 - "three.js Internals 82"
Cohesion: 0.36
Nodes (7): s(), B(), H(), O(), P(), V(), z()

### Community 88 - "Audio Routing and Loops"
Cohesion: 0.46
Nodes (6): audio_router(), load_config(), log(), main(), run_cava(), weather_loop()

### Community 89 - "three.js Internals 89"
Cohesion: 0.32
Nodes (3): am(), rm, sm()

### Community 96 - "Music Detection Rules"
Cohesion: 0.29
Nodes (4): _base(), classify(), _matches(), _url_verdict()

### Community 98 - "three.js Internals 98"
Cohesion: 0.29
Nodes (4): da(), r(), n, wd

### Community 104 - "three.js Internals 104"
Cohesion: 0.33
Nodes (3): Jr(), qn(), Yn()

### Community 127 - "three.js Internals 127"
Cohesion: 0.50
Nodes (3): ih, lh(), Ph

## Knowledge Gaps
- **9 isolated node(s):** `Music Wallpaper README`, `package/contents/ui/main.qml`, `systemd/spotify-earth-wallpaper.service`, `LRCLIB`, `Open-Meteo` (+4 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 1010 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **106 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `Ui` connect `three.js Internals 1` to `three.js Internals 0`, `three.js Internals 8`, `three.js Internals 9`, `three.js Internals 15`, `three.js Internals 18`, `three.js Internals 19`, `three.js Internals 24`, `three.js Internals 152`, `three.js Internals 36`, `three.js Internals 45`, `three.js Internals 46`, `three.js Internals 55`, `three.js Internals 65`, `three.js Internals 66`, `three.js Internals 81`, `three.js Internals 82`, `three.js Internals 92`, `three.js Internals 93`, `three.js Internals 107`, `three.js Internals 108`, `three.js Internals 115`, `three.js Internals 122`?**
  _High betweenness centrality (0.102) - this node is a cross-community bridge._
- **What connects `Music Wallpaper README`, `package/contents/ui/main.qml`, `systemd/spotify-earth-wallpaper.service` to the rest of the system?**
  _9 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `three.js Internals 0` be split into smaller, more focused modules?**
  _Cohesion score 0.011695906432748537 - nodes in this community are weakly interconnected._
- **Why does `ti` connect `three.js Internals 7` to `three.js Internals 0`, `three.js Internals 2`, `three.js Internals 3`, `three.js Internals 6`, `three.js Internals 8`, `three.js Internals 145`, `three.js Internals 18`, `three.js Internals 19`, `three.js Internals 24`, `three.js Internals 152`, `three.js Internals 27`, `three.js Internals 36`, `three.js Internals 44`, `three.js Internals 45`, `three.js Internals 55`, `three.js Internals 57`, `three.js Internals 61`, `three.js Internals 66`, `three.js Internals 70`, `three.js Internals 72`, `three.js Internals 82`, `three.js Internals 93`, `three.js Internals 99`, `three.js Internals 100`, `three.js Internals 111`, `three.js Internals 115`, `three.js Internals 116`?**
  _High betweenness centrality (0.052) - this node is a cross-community bridge._
- **Should `three.js Internals 1` be split into smaller, more focused modules?**
  _Cohesion score 0.0370843989769821 - nodes in this community are weakly interconnected._
- **Why does `Ii` connect `three.js Internals 10` to `three.js Internals 0`, `three.js Internals 9`, `three.js Internals 4`, `three.js Internals 112`?**
  _High betweenness centrality (0.052) - this node is a cross-community bridge._
- **Should `three.js Internals 2` be split into smaller, more focused modules?**
  _Cohesion score 0.05612244897959184 - nodes in this community are weakly interconnected._