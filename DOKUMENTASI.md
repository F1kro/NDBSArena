# Dokumentasi Kode — NDBS Arena

Game platformer kooperatif multiplayer (2–5 pemain) berbasis Java Swing.
Arsitektur: **TCP untuk matchmaking/lobi**, **UDP untuk gameplay real-time**, **SQLite untuk data pemain, match, dan leaderboard**.

---

## 1. Gambaran Arsitektur

```
 ┌──────────── CLIENT (GameApp) ─────────────┐
 │  Menu → Pilih Avatar → Lobi → Game → Hasil │
 └──────┬───────────────────────────┬─────────┘
        │ TCP :5000 (JSON + panjang) │ UDP :6000–6100 (JSON datagram)
        ▼                           ▼
 ┌──────────────────┐   bikin   ┌──────────────────┐
 │ MatchmakingServer│ ────────► │ GameServer (per  │
 │ (lobi, antrean)  │   room    │ room, 30 tick/s) │
 └────────┬─────────┘           └────────┬─────────┘
          │                              │ hasil match
          ▼                              ▼
             ┌────────────── Database (SQLite) ─────┐
             │ players, matches, match_players,     │
             │ leaderboard                          │
             └──────────────────────────────────────┘
```

### Alur satu permainan
1. **Client konek TCP** ke MatchmakingServer → server kirim `welcome`.
2. Client kirim `watch_avatars` → server kirim daftar avatar yang sedang dipakai (`avatars`).
3. Client kirim `join_queue` (username + avatar) → server balas `queue_joined`, lalu rutin kirim `queue_status`.
4. Saat ada pemain menekan START (`start_match`, minimal 2 pemain) atau lobi penuh (5 pemain), server:
   - ambil port UDP kosong dari **PortPool**,
   - buat record match di **Database**,
   - jalankan **GameServer** UDP baru di thread sendiri,
   - kirim `match_found` (host, port, room_id, player_id, slot) ke semua anggota.
5. **Client pindah ke UDP**: kirim `hello` → server balas `welcome`. Setelah semua pemain terhubung, game mulai.
6. Tiap frame client kirim `input` (kiri/kanan/lompat + nomor `seq`); server menjalankan fisika 30 kali per detik dan broadcast `state` (snapshot) ke semua pemain. `ping`/`pong` untuk mengukur RTT.
7. Game selesai (semua stage tamat / semua pemain keluar) → server kirim `match_end`, **GameLogger** menyimpan hasil ke database, port dikembalikan, room dilepas.
8. Client meminta `get_leaderboard` lewat TCP untuk layar hasil.

### Konsep jaringan yang bisa ditonjolkan saat presentasi
| Konsep | Di mana |
|---|---|
| **Message framing TCP** (4 byte panjang + isi JSON) | `Net.sendMessage` / `Net.recvMessage` |
| **UDP datagram + batas ukuran** (≤ 1200 byte, menghindari fragmentasi IP) | `Net.encodeDatagram`, `GameServer.fitsDatagram` |
| **Server-authoritative** (client hanya kirim input, posisi dihitung server) | `GameSession.step` |
| **Tick rate tetap** 30 Hz | `GameServer.serveForever`, `Config.TICK_RATE` |
| **Membuang paket usang/terbalik urutan** (nomor `seq` dan `tick`) | `GameSession.setInput`, `NetClient.Game.receiveLoop` |
| **Retry `hello`** karena UDP tidak menjamin sampai | `NetClient.Game.poll` |
| **Timeout pemain diam** (crash / koneksi putus) | `GameSession.dropStalePlayers` |
| **Thread per client** di server TCP | `MatchmakingServer.handleClient` |
| **Interpolasi/smoothing** di client agar gerakan halus | `Renderer.smooth` |
| **Pool port dinamis** satu port UDP per room | `PortPool` |

---

## 2. Struktur Folder

```
NDBSArena/
├── build.bat / run_server.bat / run_game.bat   skrip build & jalan
├── lib/sqlite-jdbc-3.36.0.3.jar                driver SQLite
├── data/ndbs_arena.db                          database
├── assets/ (audio, avatars, sprites, ui)       aset game
└── src/ndbs/
    ├── shared/        dipakai client & server (config, protokol, JSON, jaringan, stage)
    ├── database/      akses SQLite
    ├── server/matchmaking/   server TCP lobi
    ├── server/game/          server UDP gameplay + fisika
    ├── client/        tampilan Swing, jaringan client, suara
    └── tools/         titik masuk program (main)
```

Cara menjalankan: `build.bat` → `run_server.bat` → `run_game.bat [username] [ip_server]` (di tiap PC pemain).

---

## 3. Penjelasan per File dan Method

### 3.1 `tools/` — titik masuk program

#### `ServerMain.java` — menjalankan server
| Method | Fungsi |
|---|---|
| `main(args)` | Baca argumen (`--host`, `--port`, `--advertise-host`), buka Database, buat MatchmakingServer beserta launcher GameServer, lalu jalankan server sampai dimatikan. |
| `next(args, index, flag)` | Ambil nilai setelah sebuah flag argumen; error bila kosong. |
| `parseInt(value, def)` | Ubah teks ke angka, pakai default bila gagal. |
| `printUsage()` | Tampilkan cara pakai di konsol. |

#### `ClientMain.java` — menjalankan client
| Method | Fungsi |
|---|---|
| `main(args)` | Baca `--username`, `--host`, `--port`, cek ada layar (bukan headless), lalu panggil `GameApp.runGame`. |
| `next`, `parseInt`, `printUsage` | Sama seperti di ServerMain. |

---

### 3.2 `shared/` — kode bersama

#### `Config.java` — semua konstanta
Berisi angka pengaturan: versi protokol, port matchmaking (5000), rentang port game (6000–6100), `TICK_RATE` 30, batas datagram 1200 byte, gravitasi, kecepatan pemain/bot, skor, ukuran party (2–5), aturan lobi, jumlah avatar, path database.

| Method | Fungsi |
|---|---|
| `env(key, def)` | Baca environment variable, atau pakai default. |
| `intEnv(key, def)` | Sama, tapi hasilnya angka. |

#### `Protocol.java` — kamus pesan
Daftar konstanta tipe pesan (`join_queue`, `match_found`, `hello`, `input`, `state`, `match_end`, …) dan kode error (`username_in_use`, `avatar_taken`, `server_full`, …).

| Method | Fungsi |
|---|---|
| `makeMessage(type, key, value, …)` | Membuat pesan `Map` dengan field `type` dan pasangan key-value. |
| `errorMessage(code, message)` | Membuat pesan bertipe `error`. |
| `now()` | Waktu sekarang dalam detik (dipakai untuk timestamp ping). |

#### `Net.java` — kirim/terima TCP & UDP
| Method | Fungsi |
|---|---|
| `sendMessage(sock, msg)` | Kirim pesan TCP: **4 byte panjang** lalu isi JSON (framing, karena TCP adalah stream tanpa batas pesan). |
| `readExactly(in, n)` | Baca tepat *n* byte dari stream (TCP bisa datang terpotong). |
| `recvMessage(sock)` | Baca header panjang, validasi ≤ 64 KB, baca isi, parse JSON. |
| `setSocketOptions(serverSock)` | Atur `SO_REUSEADDR` pada server socket. |
| `enableHighResTimer()` | Trik di Windows agar `sleep` presisi 1 ms (tick game lebih stabil). |
| `configureUdpSocket(sock)` | Atur buffer kirim/terima socket UDP. |
| `sendDatagram(sock, addr, msg)` | Kirim satu pesan sebagai paket UDP. |
| `datagram(bytes, addr)` | Bungkus byte menjadi `DatagramPacket`. |
| `encodeDatagram(msg)` | Ubah pesan ke byte dan tolak bila melebihi 1200 byte. |
| `recvDatagram(data, len)` | Ubah byte paket yang diterima menjadi `Map`; `null` bila rusak. |
| `isPortFree(host, port, udp)` | Cek apakah port bisa dipakai. |

#### `Json.java` — parser/penulis JSON buatan sendiri (tanpa library)
| Method | Fungsi |
|---|---|
| `write(value)` | Ubah Map/List/angka/string menjadi teks JSON. |
| `writeValue`, `writeNumber`, `writeString` | Pembantu `write` per tipe data (string di-escape). |
| `parse(text)` | Ubah teks JSON menjadi Map/List/Double/String/Boolean. |
| `Parser` (`parseObject`, `parseArray`, `parseString`, `parseNumber`, `expect`) | Parser rekursif yang membaca karakter per karakter. |
| `asMap`, `asList`, `asString`, `asDouble`, `asInt`, `asBool` | Ambil nilai dengan tipe tertentu secara aman (ada default). |
| `round1(v)` | Bulatkan ke 1 desimal (memperkecil ukuran paket). |

#### `Log.java` — logger sederhana
| Method | Fungsi |
|---|---|
| `of(name)` | Buat logger bernama. |
| `info`, `warn`, `error`, `debug` | Cetak log dengan level masing-masing (dengan jam). |
| `print(level, msg, toErr)` | Format dan cetak satu baris log. |

#### `Stages.java` — data 3 stage
Berisi ukuran dunia, dan untuk tiap stage: platform, jurang, duri, bintang, bot, checkpoint, bendera.

| Method / class | Fungsi |
|---|---|
| `StageSpec` | Wadah data satu stage. |
| `BotSpec` | Posisi awal & jalur patroli satu bot. |
| `ground(x0, x1)` | Membuat balok tanah. |
| `count()` | Jumlah stage. |
| `get(n)` | Ambil stage ke-*n*. |
| `isLast(n)` | Apakah stage terakhir. |
| `spawnFor(stage, slot)` | Titik muncul awal pemain sesuai slot. |
| `checkpointSpawn(stage, slot)` | Titik muncul setelah checkpoint tersentuh. |
| `spawns(firstX)` | Membuat daftar titik spawn berjajar. |
| `concat(a, b)` | Gabung dua array. |

---

### 3.3 `database/`

#### `Database.java` — akses SQLite (semua method `synchronized` agar aman dipanggil banyak thread)
| Method | Fungsi |
|---|---|
| `Database()` / `Database(path)` | Buka file database dan buat tabel (`players`, `matches`, `match_players`, `leaderboard`) bila belum ada. |
| `migrateLegacyTwoPlayerMatches()` | Memindahkan data match format lama (2 pemain) ke format party. |
| `tableHasColumn(table, col)` | Cek kolom ada di tabel (untuk migrasi). |
| `close()` | Tutup koneksi. |
| `getDbPath()` | Lokasi file database. |
| `getOrCreatePlayer(username)` | Ambil pemain; buat baru jika belum ada. |
| `getPlayer(id)` | Ambil pemain dari id. |
| `createMatch(playerIds)` | Buat match baru berstatus berjalan + anggota partynya; kembalikan id match. |
| `finishMatch(...)` | Tandai match selesai (`win`/`fail`), simpan waktu, skor tim, stage, kematian, skor tiap pemain — dalam satu transaksi. |
| `getMatch(id)` / `getMatchRow(id)` | Ambil data satu match. |
| `getMatchPlayers(id)` | Ambil anggota party sebuah match. |
| `getRecentMatches(limit)` | Match terbaru. |
| `refreshLeaderboardEntry(playerId)` | Hitung ulang total match, menang, dan waktu terbaik pemain. |
| `getTopLeaderboard(limit)` | Leaderboard perorangan. |
| `getTopTeamLeaderboard(limit)` | Leaderboard tim (waktu tercepat). |
| `recordMatchResult(...)` | `finishMatch` + perbarui leaderboard semua anggota. |
| `rollbackQuietly()` | Batalkan transaksi saat error. |
| `utcNow()`, `round()`, `playerRow()`, `rowToMap()` | Pembantu waktu, pembulatan, dan konversi `ResultSet` ke `Map`. |

---

### 3.4 `server/matchmaking/` — server TCP lobi

#### `MatchmakingServer.java` — inti lobi
| Method | Fungsi |
|---|---|
| `MatchmakingServer(host, port, db, advertiseHost, launcher)` | Siapkan server, PortPool, dan RoomAllocator. |
| `serveForever()` | Buka `ServerSocket`, jalankan thread lobi, lalu `accept()` terus — **satu thread per client**. |
| `lobbyLoop()` | Tiap 250 ms: cek apakah match harus dimulai, lalu broadcast status antrean. |
| `broadcastQueueStatus()` | Kirim jumlah pemain antre, minimal/maksimal, sisa waktu ke semua yang antre. |
| `handleClient(session)` | Siklus satu client: kirim `welcome`, baca pesan terus-menerus, bersihkan saat putus. |
| `dispatch(session, msg)` | Arahkan pesan ke handler sesuai `type`. |
| `handleJoinQueue(...)` | Validasi username (unik, format), avatar (belum dipakai), cek server penuh, masukkan ke antrean. |
| `handleLeaveQueue(session)` | Keluarkan pemain dari antrean. |
| `handleStartMatch(session)` | Pemain minta mulai sekarang; ditolak bila < 2 pemain. |
| `handleGetLeaderboard(...)` | Kirim leaderboard dari database. |
| `pairWaitingPlayers()` / `pairOnce()` | Bentuk room selama antrean memenuhi syarat. |
| `takePartyLocked()` | Ambil hingga 5 pemain dari antrean bila lobi siap (penuh / timer). |
| `launchParty(party, stillQueued)` | Buat room, jalankan GameServer, kabari semua anggota. |
| `sendMatchFound(room, session, slot)` | Kirim `match_found` berisi alamat UDP, room, slot. |
| `removeFromQueueLocked(session)` | Hapus dari antrean (dipanggil saat lock dipegang). |
| `dropSession(session)` | Bersihkan client yang putus: antrean, username, klaim avatar, room. |
| `abortRoom(room, leaver)` | Batalkan room jika anggota keluar sebelum game mulai; catat `fail` di DB. |
| `releaseRoom(room)` | Lepas room dan avatar setelah match selesai. |
| `releaseClaimsLocked`, `releaseRoomClaims` | Lepas klaim avatar per sesi / per room. |
| `avatarsMessage()` / `broadcastAvatars()` | Kirim daftar avatar terpakai ke client yang sedang memilih. |
| `shutdown()` | Matikan server dan tutup semua client. |
| `address()` | Alamat server. |
| `queueSize()` | Jumlah pemain dalam antrean. |
| `tryInt(v)` | Konversi angka aman. |
| `defaultLauncher(db, releaser)` | Membuat fungsi yang menjalankan `GameServer` di thread baru untuk tiap room, lalu melepas room setelah selesai. |
| `RoomReleaser` (interface) | Callback untuk melepas room. |

#### `ClientSession.java` — satu koneksi client TCP
| Method | Fungsi |
|---|---|
| `ClientSession(sock, addr)` | Simpan socket & alamat. |
| `peer()` | Alamat client dalam bentuk teks (untuk log). |
| `send(msg)` | Kirim pesan (synchronized agar tidak bertabrakan antar thread). |
| `sendSafe(msg)` | Kirim, kembalikan `false` bila gagal tanpa melempar error. |
| `close()` | Tutup koneksi. |

#### `MatchRoom.java` — data satu room
| Method | Fungsi |
|---|---|
| `MatchRoom(roomId, host, port, matchId, party)` | Simpan identitas room dan anggota. |
| `size()` | Jumlah pemain. |
| `slotOf(session)` | Nomor slot seorang pemain. |
| `playerSpecs()` | Daftar pemain (id, username, slot, avatar) untuk GameServer & client. |
| `others(session)` | Anggota lain selain pemain tertentu. |

#### `PortPool.java` — pool port UDP
| Method | Fungsi |
|---|---|
| `PortPool()` / `PortPool(start, end)` | Rentang port (default 6000–6100). |
| `acquire()` | Ambil port kosong (dicek benar-benar bebas). |
| `release(port)` | Kembalikan port. |
| `size()` | Jumlah port tersisa. |

#### `RoomAllocator.java` — pembuat room
| Method | Fungsi |
|---|---|
| `RoomAllocator(db, pool, advertiseHost, launcher)` | Simpan dependensi. |
| `hasLauncher()` | Cek launcher game server sudah diatur. |
| `createRoom(party)` | Ambil port, buat match di DB, buat `MatchRoom`. |
| `launchGameServer(room)` | Jalankan GameServer untuk room. |
| `releaseRoom(room)` | Hapus room dan kembalikan port. |

---

### 3.5 `server/game/` — server UDP gameplay

#### `GameServer.java` — satu server UDP per room
| Method | Fungsi |
|---|---|
| `GameServer(roomId, matchId, players, port, db)` | Buka `DatagramSocket` dan buat `GameSession`. |
| `boundPort()` | Port UDP yang dipakai. |
| `stop()` | Hentikan loop. |
| `serveForever()` | **Game loop utama**: baca semua paket → `step()` fisika tiap 1/30 detik → broadcast `state`; tangani timeout menunggu pemain dan pemain diam. |
| `sessionStarted()` | Apakah game sudah mulai. |
| `drainSocket()` | Baca semua paket yang mengantre tanpa blocking. |
| `findSenderId(addr)` | Cari pemain dari alamat IP:port pengirim. |
| `handleDatagram(msg, addr, id)` | Proses `hello` (daftarkan alamat, balas `welcome`), `input`, `ping` (balas `pong`), `leave`. |
| `broadcastState()` | Kirim snapshot ke semua pemain. |
| `broadcast(msg)` | Kirim satu pesan ke semua pemain. |
| `sendDatagramSafe(addr, msg)` | Kirim paket, abaikan bila gagal. |
| `onSessionFinish(session)` | Callback saat game selesai. |
| `finishAndShutdown()` | Kirim `match_end` (beberapa kali, karena UDP bisa hilang), simpan hasil, tutup socket. |
| `fitsDatagram(msg)` | Cek pesan muat dalam 1200 byte. |
| `monotonic()`, `sleep()` | Pembantu waktu. |
| `usernames()` | Daftar username (untuk log). |

#### `GameSession.java` — logika pertandingan (server-authoritative)
| Method | Fungsi |
|---|---|
| `GameSession(roomId, matchId, players, onFinish)` | Buat pemain dan muat stage 1. |
| `loadStage(n)` | Muat platform, bot, bintang, duri, bendera stage *n*; posisikan pemain. |
| `advanceStage()` | Pindah ke stage berikutnya, atau selesai bila stage terakhir. |
| `triggerSharedDeath(reason)` | **Mekanik kooperatif**: satu mati, seluruh tim mati. |
| `respawnTeam()` | Hidupkan semua pemain di spawn/checkpoint. |
| `registerAddress(id, addr)` | Catat alamat UDP pemain saat `hello`. |
| `isReady()` | Semua pemain sudah terhubung. |
| `setInput(id, payload)` | Simpan input terbaru; **tolak `seq` lama** (paket terbalik urutan). |
| `dropPlayer(id)` | Keluarkan pemain. |
| `touch(id)` | Catat waktu terakhir pemain mengirim paket. |
| `dropStalePlayers(timeout)` | Keluarkan pemain yang diam terlalu lama. |
| `allPlayersGone()` | Semua pemain sudah keluar. |
| `step(dt)` | **Satu tick**: terapkan input & fisika, gerakkan bot, cek jurang/duri/bot/bintang/checkpoint/bendera. |
| `resolveBotCollisions()` | Injak bot dari atas = skor + memantul; tabrak samping = mati. |
| `resolveStars()` | Ambil bintang = skor. |
| `resolveCheckpoint()` | Simpan titik respawn baru. |
| `resolveFlag()` | Sentuh bendera = stage selesai. |
| `finish()` | Akhiri game dan panggil callback. |
| `snapshot()` | Data kondisi game yang dikirim ke client tiap tick. |
| `finalResult()` | Hasil akhir: status, waktu, skor tim, stage, kematian, statistik pemain. |
| `getRoomId`, `getMatchId`, `getStatus`, `getTick`, `getElapsed`, `getStageNumber`, `getDeathsTotal`, `getPlayers`, `getAddresses`, `usernames` | Getter untuk GameServer & GameLogger. |

#### `Physics.java` — fisika sederhana
| Method | Fungsi |
|---|---|
| `aabbOverlap(a, b)` | Cek tabrakan dua kotak (AABB). |
| `moveAndCollide(body, vx, vy, platforms, dt)` | Gerakkan pemain per sumbu X lalu Y dan hentikan bila menabrak platform. |
| `applyPlayerPhysics(player, platforms, dt)` | Terapkan input kiri/kanan, lompat, dan gravitasi. |
| `isInAnyPit(body, pits, h)` | Pemain jatuh ke jurang. |
| `touchesSpike(body, spikes)` | Pemain kena duri. |
| `touchesCheckpoint(body, cp)` | Pemain masuk area checkpoint. |

#### `Entities.java` — objek dalam game
| Class | Method penting |
|---|---|
| `PlayerState` | `setRespawnPoint`, `resetRespawnToStageSpawn`, `rect` (hitbox), `respawn`, `kill`, `toNetwork` (data untuk client), `clampAvatar`. |
| `BotState` | `rect`, `toNetwork` — musuh yang berpatroli. |
| `StarState` | `rect`, `toNetwork` — bintang (skor). |
| `Spike` | `rect`, `toNetwork` — duri. |
| `Flag` | `rect` — bendera finish. |

#### `GameLogger.java` — simpan hasil
| Method | Fungsi |
|---|---|
| `saveMatchResult(db, session)` | Simpan match selesai (`win`). |
| `saveMatchAborted(db, session)` | Simpan match batal (`fail`). |
| `playerStats(result)` | Ambil statistik tiap pemain dari hasil akhir. |

---

### 3.6 `client/` — aplikasi pemain

#### `GameApp.java` — window utama & state machine
State: `MENU_TYPING → SELECT_LOADOUT → CONNECTING → QUEUE → IN_GAME → FINISHED`.

| Method | Fungsi |
|---|---|
| `GameApp(host, port, username)` | Buat window, renderer, ikon. |
| `GamePanel.paintComponent` | Gambar layar. |
| `keyTyped/keyPressed/keyReleased` | Tangkap keyboard. |
| `toggleFullscreen()` | Masuk/keluar fullscreen (F11). |
| `start()` | Tampilkan window, nyalakan musik, jalankan loop 60 fps. |
| `awaitExit()` / `quit()` / `cleanup()` | Menunggu ditutup lalu membersihkan koneksi & suara. |
| `handleKeydown(code, char)` | Aksi tombol per layar (ketik nama, pilih avatar, START, keluar). |
| `readInput()` | Baca tombol kiri/kanan/lompat. |
| `KeyboardState.isDown` | Cek tombol sedang ditahan. |
| `update()` | Logika per frame sesuai state. |
| `startConnect()` | Konek TCP ke matchmaking. |
| `nextFreeAvatar(from, dir)` | Cari avatar berikutnya yang belum dipakai. |
| `processMatchmakingMessages()` | Tanggapi pesan TCP (welcome, avatars, queue_status, match_found, error, leaderboard). |
| `onMatchFound(msg)` | Buka koneksi UDP ke GameServer dan masuk game. |
| `tickGame()` | Kirim input, baca state terbaru, cek `match_end`. |
| `trackSounds(state)` | Bandingkan state lama/baru untuk memutar efek suara (lompat, koin, mati). |
| `draw`, `drawMenu`, `drawLoadout`, `drawQueue`, `drawGame`, `drawFinished` | Gambar tiap layar. |
| `returnToMenu()` | Putus koneksi, kembali ke menu. |
| `runGame(host, port, username)` | Titik masuk dari `ClientMain`. |

#### `NetClient.java` — jaringan client
**`Matchmaking` (TCP)**
| Method | Fungsi |
|---|---|
| `connect(timeout)` | Buka socket TCP dan thread pembaca. |
| `readLoop()` | Baca pesan terus-menerus ke antrean thread-safe. |
| `send(msg)` | Kirim pesan. |
| `joinQueue(avatar)` | Masuk lobi dengan avatar. |
| `startMatch()` | Minta mulai match. |
| `requestLeaderboard(limit)` | Minta leaderboard. |
| `poll()` | Ambil semua pesan yang sudah masuk (non-blocking). |
| `close()` | Tutup koneksi. |

**`Game` (UDP)**
| Method | Fungsi |
|---|---|
| `Game(host, port, playerId, roomId)` | Buat socket UDP dan thread penerima. |
| `sendHello()` | Kirim salam pertama ke GameServer. |
| `sendPing()` | Kirim ping (untuk RTT/ping di HUD). |
| `sendInput(left, right, jump)` | Kirim input dengan nomor `seq` naik. |
| `sendLeave()` | Beri tahu server bahwa keluar. |
| `poll()` | Kirim ulang `hello` sampai dibalas, dan ping berkala. |
| `receiveLoop()` | Terima `welcome`, `pong` (hitung RTT), `state` (**buang tick yang lebih lama**), `match_end`. |
| `close()` | Tutup socket. |
| `monotonic()` | Waktu monoton. |

#### `Renderer.java` — semua grafis
| Method | Fungsi |
|---|---|
| `Renderer(w, h)` / `setViewWidth(w)` | Siapkan kamera, font, latar; sesuaikan rasio layar. |
| `Camera.update(players)` / `toScreen(x, y)` | Kamera mengikuti rata-rata posisi pemain; konversi koordinat dunia ke layar. |
| `buildSky()` / `buildHills()` | Gambar latar langit, bukit, awan, semak (sekali di awal). |
| `avatarImage`, `sprite`, `uiImage`, `bodySprite` | Muat gambar dari `assets/` dengan cache; ganti warna baju sesuai slot. |
| `bodyColour(slot)` | Warna tiap pemain. |
| `drawFrame(g, state, myId, …)` | Gambar satu frame game lengkap. |
| `drawPlatforms`, `drawTiled`, `drawPits`, `drawCheckpoint`, `drawSpikes`, `drawFlag`, `drawStars`, `drawBots`, `drawPlayers` | Gambar tiap jenis objek. |
| `drawMarioPlayer`, `drawFaceHead`, `drawSprite` | Gambar karakter dengan kepala foto avatar. |
| `smooth(key, x, y[, factor])` | **Interpolasi** posisi dari server agar gerakan halus walau update 30 Hz. |
| `currentStage(state)` | Ambil stage yang sedang dimainkan. |
| `drawHud` | Panel info: stage, skor, bintang, ping. |
| `drawOverlay`, `drawMenu`, `drawLoadoutMenu`, `drawLogoBadge` | Layar menu & pesan. |
| `buildPixelFont`, `pixelTextWidth`, `drawPixelText`, `drawPixelPanel`, `shadowString`, `drawCentred` | Teks & panel bergaya pixel. |
| `lerp`, `asMap`, `listOfMaps` | Pembantu. |

#### `Sfx.java` — suara
| Method | Fungsi |
|---|---|
| `init()` | Muat semua suara di background dan putar musik. |
| `loadAll()` / `open(file, gain)` | Baca file `.wav` menjadi `Clip`. |
| `play(name)` | Putar satu efek dari awal. |
| `toggleMute()` | Bisukan/nyalakan suara (tombol M). |
| `shutdown()` | Hentikan dan tutup semua suara. |

---

## 4. Catatan Pembersihan Kode (7 Desember 2026)

Backup sebelum pembersihan: `d:\KULIAH\SEM7\Prognet\NDBSArena_backup_sebelum_cleanup.zip`.

**File dihapus**
- `shared/Level.java` — kelas lama (`@Deprecated`), digantikan `Stages.java`, tidak dipakai.
- `tools/SoloMain.java` — rusak: memanggil `ndbs.client.SoloGame` yang source-nya sudah tidak ada.
- `tools/SmokeTest.java`, `GameRuleTest.java`, `DbSelfTest.java`, `NetDiag.java` — alat tes/diagnostik pengembangan, tidak dipakai game maupun skrip `.bat`.
- `assets/ui/logo_ndbs.png` — gambar tidak dipakai.
- Folder `build/` dibuat ulang dari source yang sudah bersih.

**Method/konstanta tidak terpakai yang dihapus**
- `NetClient`: `lossPercent`, `connectTcp`, `joinQueue()` tanpa argumen, counter `stateCount`/`missingStates`/`staleStates`/`helloCount`.
- `Renderer`: `viewWidth`, `setFonts`, warna `COL_GROUND`/`COL_PLAYER_1`/`COL_PLAYER_2`.
- `Sfx`: `isMuted`.
- `Database`: `getMatchSummary`, `createMatch(int,int)`, `finishMatch` & `recordMatchResult` versi 2 pemain.
- `GameSession`: `scoreOf`, `getStage`, `isCheckpointReached`, `getBots`, `getSpikeBodies`, `getStars`, `getLastSeen`, `setOnFinish`, counter `staleInputCount`.
- `Physics`: `isInPit` (yang dipakai `isInAnyPit`).
- `ClientSession`: `disableNagle`, `outputStream`.
- `MatchRoom`: `asDict`.
- `MatchmakingServer`: `setLobbyRules`, `waitUntilReady`, `connectedPlayerCount` (hanya dipakai file tes).
- `Config`: `getAdvertiseHost`, `ENCODING`, `TICK_INTERVAL`, `ROOM_IDLE_TIMEOUT`, `AVATAR_SIZE`.
- `Protocol`: `MSG_LEVEL_COMPLETE`.
- `Stages`: `hasSpikes`, `stageSnapshot`, `rowToList`.
- Beberapa `import` yang tidak terpakai.

Hasil: **9.715 → ±7.020 baris**, build sukses, server berhasil start.
