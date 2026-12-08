# Otomasi Jadwal — Backend

Backend REST API untuk sistem **Otomasi Penjadwalan Perkuliahan**: pengelolaan data akademik (mata kuliah, dosen, ruangan, lab, program studi) hingga proses generate jadwal kuliah secara otomatis. Dibangun dengan **Java 17** dan **Spring Boot 3.3.1**.

---

## Daftar Isi

- [Fitur Utama](#fitur-utama)
- [Tech Stack](#tech-stack)
- [Struktur Proyek](#struktur-proyek)
- [Arsitektur & Catatan Penting](#arsitektur--catatan-penting)
- [Daftar Endpoint API](#daftar-endpoint-api)
- [Prasyarat](#prasyarat)
- [Konfigurasi Environment](#konfigurasi-environment)
- [Cara Menjalankan](#cara-menjalankan)
- [Testing](#testing)
- [CI/CD](#cicd)
- [Roadmap](#roadmap)

---

## Fitur Utama

- **Master data akademik**: Kategori mata kuliah, Mata Kuliah, Ruangan, Lab, Dosen, Spesialisasi, Program Studi (Prodi/SubMajor), dan User (admin).
- **Autentikasi berbasis session token**: login menghasilkan token yang disimpan di database, dan dikirim ulang oleh client lewat header `Token` pada setiap request yang membutuhkan login.
- **Generate jadwal otomatis (Timeline Generation)**: proses generate dipicu oleh admin, kemudian dieksekusi oleh service komputasi terpisah (lihat [Arsitektur & Catatan Penting](#arsitektur--catatan-penting)).
- **Import / export XLSX & CSV** untuk tab Dosen, Mata Kuliah, Ruangan, Lab, Spesialisasi, dan Sub Major; Timeline bisa di-export (lihat [Import / export data](#import--export-data-xlsx--csv)).
- **Realtime status generate** lewat WebSocket, sehingga client tahu kapan proses generate sedang berjalan/selesai tanpa perlu polling.
- **Penyajian gambar** (foto dosen, dsb.) lewat endpoint dedicated berbasis path ter-enkode Base64.
- **Push notification** via Firebase Cloud Messaging (opsional).
- **Dokumentasi API otomatis** lewat Swagger/OpenAPI.

---

## Tech Stack

| Komponen | Teknologi |
|---|---|
| Bahasa & Runtime | Java 17 |
| Framework | Spring Boot 3.3.1 |
| Build tool | Maven (tersedia Maven Wrapper `mvnw` / `mvnw.cmd`) |
| Database | MariaDB 10.11 — driver `mariadb-java-client` |
| ORM | Spring Data JPA / Hibernate |
| Database testing | H2 (in-memory) |
| Security layer | Spring Security (CORS only — lihat [Autentikasi](#autentikasi-token-custom-bukan-jwt)) |
| Realtime | Spring WebSocket (`TextWebSocketHandler`) |
| Dokumentasi API | springdoc-openapi (Swagger UI) |
| Push Notification | Firebase Admin SDK |
| Email | Spring Mail (SMTP) |
| Image processing | Thumbnailator |
| Import / export | Apache POI (`poi-ooxml`, XLSX) + Apache Commons CSV |
| Data dummy/testing | JavaFaker |
| Monitoring | Spring Boot Actuator |
| Container | Docker (multi-stage build) + Docker Compose |
| CI/CD | Jenkins (`Jenkinsfile`) |

---

## Struktur Proyek

```
Otomasi-Jadwal-Backend/
├── src/main/java/com/jadwal/restfulapi/
│   ├── JadwalApplication.java       # Entry point
│   ├── controller/                  # REST controller
│   ├── service/                     # Business logic
│   ├── repository/                  # Spring Data JPA repository
│   ├── model/                       # Entity JPA (Course, Lecturer, Room, Schedule, dst.)
│   ├── model/enums/                 # Enum: Day, Role, Religion
│   ├── dto/                         # Request/response DTO
│   ├── config/                      # Security, CORS, Swagger, WebSocket, Firebase, Web MVC
│   ├── interceptor/                 # Interceptor global (lock saat proses generate)
│   ├── handler/                     # WebSocket handler (broadcast status generate)
│   ├── annotation/                  # Anotasi custom untuk dokumentasi Swagger
│   ├── seeder/                      # Auto-seed data awal (slot jadwal, status generate)
│   └── util/                        # Helper (hash password, kode HTTP, error message)
├── src/main/resources/
│   └── application.properties       # Konfigurasi utama (dibaca dari environment variable)
├── src/test/                        # Unit test, feature test, integration test
├── .env.example                     # Contoh variabel environment
├── Dockerfile                       # Multi-stage build (Maven builder → JRE Alpine runtime)
├── docker-compose.deploy.yml        # Compose untuk deployment (app + MariaDB + phpMyAdmin)
├── jenkins-docker-compose.yaml      # Compose untuk menjalankan server Jenkins
├── Jenkinsfile                      # Pipeline CI/CD
├── mvnw / mvnw.cmd                  # Maven wrapper
└── pom.xml                          # Dependensi & konfigurasi build Maven
```

---

## Arsitektur & Catatan Penting

### Autentikasi: token custom, bukan JWT

- Spring Security (`SecurityConfig`) hanya dipakai untuk konfigurasi **CORS**; semua request pada level filter Spring Security diizinkan lewat (`permitAll`).
- Autentikasi dilakukan **manual di setiap method controller**: controller membaca header `Token`, lalu memvalidasinya lewat `AuthService.findSessionBySessionToken(token)` terhadap tabel `Session`. Token tidak valid/kadaluarsa akan menghasilkan `401 Unauthorized`.
- Anotasi `@NoAuth` pada controller **hanya memengaruhi tampilan Swagger UI** (menandai endpoint mana yang tidak butuh gembok Token di dokumentasi) — anotasi ini tidak melakukan pemblokiran otomatis apa pun; validasi token tetap ditulis manual per endpoint.
- Session kadaluarsa dibersihkan otomatis setiap 5 detik lewat scheduled task (`SchedulingService`).
- Role yang tersedia (`Role` enum): `PRODI` (Prodi Admin), `BAA` (BAA Admin), `PM` (PM Admin), `NTHUM` (NTHUM Admin), `SUPERADMIN` (Super Admin). Otorisasi per-role dicek manual di service/controller terkait.

### Generate jadwal didelegasikan ke service komputasi terpisah

Proses generate jadwal **tidak dihitung di dalam backend Java ini**. Backend hanya berperan sebagai *pemanggil* (trigger) — komputasi algoritma penjadwalan sengaja dijalankan di proses/service terpisah agar tidak membebani proses backend utama.

Alurnya:

1. Admin (`SUPERADMIN`/`BAA`/`PRODI`) memanggil `POST /api/v1/timeline/generate` dengan body `{ "academicPeriodId": "<id>" }` beserta header `Token`. Tahun ajaran dan semester diambil dari periode terdaftar (lihat [Tahun ajaran & semester](#tahun-ajaran--semester)); `academicYear`/`isOdd` yang ikut dikirim diabaikan.
2. Backend menandai status `isGenerating = true`, membuat `secretKey`, lalu memanggil secara **asynchronous (fire-and-forget)** service eksternal di:
   ```
   http://startgenerate-service:8082/startGenerate
   ```
   Service ini dikelola dan di-deploy secara terpisah dari repository ini, dan harus dapat diakses dari jaringan yang sama dengan backend (mis. Docker network yang sama, dengan nama host `startgenerate-service`).
3. Selama proses generate berjalan, `RequestInterceptor` memblokir semua request tulis (`POST`/`PUT`/`PATCH`/`DELETE`) selain ke `AuthController`, `UserController`, dan `timeline/generateComplete` — response `409 Conflict`.
4. Setelah selesai, service eksternal memanggil balik `POST /api/v1/timeline/generateComplete` dengan body berisi `secretKey` untuk menandai proses selesai dan membuka kembali lock tulis. Kalau generate **gagal**, service eksternal memanggil `POST /api/v1/timeline/stopGenerate` (body JSON berisi `secretKey` dan `error`). Kedua endpoint ini dikecualikan dari lock tulis.
   - Selama generate berjalan, `GET /timeline/lectures` tetap menampilkan timeline **sebelumnya**.
   - Kalau generate gagal, atau selesai tetapi tidak ada satu pun jadwal yang tersimpan, timeline sebelumnya dikembalikan (bukan diganti timeline kosong). Status WebSocket menyertakan field `message` berisi alasannya. Untuk hasil kosong, pesannya ditambah diagnosa data (`GenerationDiagnosticService`), mis. `Generation Produced No Schedule, Previous Timeline Kept: 24 Of 24 Odd Semester Courses Have No Specialization; 2 Lab Courses Have No Lab With A Matching Specialization`. Course hanya bisa diajar dosen yang punya minimal satu spesialisasi yang sama, dan course lab butuh lab dengan spesialisasi yang sama.
   - Jaring pengaman: kalau callback dari service eksternal tidak pernah sampai (service mati, error, timeout 30 menit), backend tetap melepas lock begitu HTTP call ke `startGenerate` selesai, supaya sistem tidak terkunci selamanya.
5. Perubahan status generate (`isGenerating`, `isOdd`, `academicYear`) di-broadcast realtime ke seluruh client yang terhubung ke WebSocket `/status`.

> Tanpa service eksternal tersebut berjalan, seluruh endpoint CRUD lain tetap berfungsi normal; `POST /generate` akan langsung gagal dan lock tulis dilepas kembali.

**Backend restart saat generate berjalan:** saat startup, kalau `is_generating` masih `true`, backend menunggu callback generator maksimal 35 menit; kalau tidak datang, lock dilepas dan timeline lama dikembalikan (`FreeTableService.recoverInterruptedGeneration`). `POST /generate` menolak periode yang kosong (`400`) atau tidak ada / sudah dihapus (`404`).

### Tahun ajaran & semester

`/api/v1/academicPeriod` menyimpan pilihan dropdown Generate Timeline: `academicYear` (tahun awal, 2000–2100; `2026` = 2026/2027) + `isOdd`. Kombinasi yang sama tidak boleh dobel. Tulis: Super Admin & BAA; baca: Super Admin, BAA, Prodi Admin (yang boleh generate). Hapus bersifat soft delete. `TimelineGeneration` menyimpan salinan tahun & semester sendiri, jadi mengubah / menghapus periode tidak mengubah riwayat. Daftar diurutkan terbaru dulu.

`/api/v1/blockedTime` menyimpan **jam blokir**: `{name, days: ["Monday", ...], startScheduleId, endScheduleId}`. Pada setiap hari yang dipilih, semua slot dari `startScheduleId` sampai `endScheduleId` (inklusif, urut jam mulai) tidak boleh dipakai. Nama maksimal 50 karakter dan unik. Hari dicentang Senin–Jumat, minimal satu. Slot akhir tidak boleh sebelum slot awal. Tulis: Super Admin & BAA (ditolak `409` saat generate berjalan); baca: Super Admin, BAA, Prodi Admin. Hapus bersifat soft delete. Efeknya:
- Generator (`Otomasi-Jadwal-Algorithm`, `filter.get_blocked_slots`) tidak menjadwalkan sesi di sana. Untuk lab, 2 slot tambahan yang tampil di timeline ikut dicek.
- Edit / merge / split timeline ke jam blokir ditolak `409` "Time Slot Is Blocked By ...".
- Sesi yang sudah ada di jam blokir (blokir dibuat setelah generate) dilaporkan `GET /timeline/conflicts` dengan `type: "BLOCKED"` dan `hasConflict: true`.
- `GET /timeline/blockedTimes` (publik) dipakai frontend untuk menggambar blok merah bernama di grid.

### Seeder saat startup (`DataSeeder`)

Dijalankan setiap aplikasi start dan aman diulang (idempotent):

- **Slot jadwal** 07:30–16:40 (50 menit) dan baris status generate (`free_tables`).
- **Super Admin pertama** — hanya kalau belum ada Super Admin aktif (lihat [Autentikasi untuk Mencoba API](#autentikasi-untuk-mencoba-api)).
- **Periode akademik dari riwayat** — hanya sekali, saat tabel `academic_periods` masih kosong sama sekali: tiap pasangan tahun + semester yang pernah dipakai generate didaftarkan, supaya dropdown tidak kosong setelah deploy pertama.
- **Kategori tetap `Entrepreneurship` dan `Umum`** — selalu ada, aktif, dan bukan prodi (`isProdi = false`). Kategori ini dipakai untuk akses NTHUM Admin (dicocokkan berdasarkan nama), jadi tidak bisa di-rename atau dihapus lewat API. Baris lama dengan ejaan `Enterpreneurship` otomatis diganti namanya (id dan relasinya tetap).

### Pengaman bentrok timeline

Sesi lab tersimpan sebagai **1 slot** (`sks_count = 1`, sama seperti yang dibooking generator) tetapi ditampilkan dan dihitung sebagai **3 slot** (`sks_count + 2`, lihat `ScheduleService.occupiedSlotCount`). Dua sesi bentrok kalau harinya sama, rentang slotnya beririsan, dan memakai ruangan yang sama atau dosen utama yang sama.

- Edit / merge / split yang menimbulkan bentrok baru ditolak dengan `409 Conflict` beserta penjelasannya.
- Bentrok yang sudah ada (mis. hasil generator yang hanya membooking 1 slot untuk lab) bisa dilihat di `GET /api/v1/timeline/conflicts`, dan tiap entry di `GET /api/v1/timeline/lectures` punya flag `hasConflict`.
- Lab yang ditaruh generator di 2 slot terakhir (sehingga 3 slotnya melewati akhir hari) **tidak** membuat timeline gagal dimuat: jam selesainya dipotong ke slot terakhir, ditandai `hasConflict`, dan muncul di `/conflicts` dengan `type: "OVERFLOW"`. Edit ke posisi yang tetap melewati akhir hari ditolak (`400`).
- Edit / merge / split dijalankan satu per satu (lock di `TimelineController`, data dibaca ulang di dalam lock), supaya dua admin yang menyimpan bersamaan tidak sama-sama lolos cek bentrok. Asumsinya backend berjalan sebagai **satu instance**.

### Import / export data (XLSX & CSV)

`DataTransferController` (`/api/v1/data/{type}`) + package `transfer/`. Satu kelas `*Transfer` per tab; `TabularFileCodec` membaca/menulis file.

| Type | Export | Import |
|---|---|---|
| `room` | semua user yang login | Super Admin, PM Admin |
| `lab` | Super Admin, PM Admin, BAA Admin | Super Admin, BAA Admin (sama dengan `POST /lab`) |
| `specialization` | Super, BAA, Prodi, PM, NTHUM | Super, BAA, Prodi, NTHUM |
| `submajor` | Prodi Admin (prodinya sendiri) | Prodi Admin (prodinya sendiri) |
| `course` | sama dengan `GET /course` per role | Super, BAA, Prodi (prodinya sendiri), NTHUM (Umum / Entrepreneurship) |
| `lecturer` | sama dengan `GET /lecturer` per role | Super, Prodi (prodinya sendiri), NTHUM (Umum / Entrepreneurship) |
| `timeline` | semua user yang login | — (export saja) |

User dan kategori/prodi sengaja tidak punya import/export (`404`).

Aturan import:

- **Baris 2 = baris contoh, tidak pernah di-import.** Baris 1 header, baris 2 (baris data pertama yang tidak kosong) selalu dilewati apa pun isinya, data mulai baris 3. Template dan export tab yang bisa di-import menulis contoh di baris 2 (kolom ID berisi `EXAMPLE (not imported)`, abu-abu miring di XLSX), jadi file export tetap bisa langsung di-import kembali. Response import menyertakan `exampleRow` (nomor baris yang dilewati). Export Timeline tidak punya baris contoh.
- **All-or-nothing**: semua baris divalidasi dulu; kalau ada satu saja yang salah, tidak ada yang disimpan dan response `400` berisi `errors: [{row, message}]` dengan nomor baris seperti di Excel.
- Baris dicocokkan lewat kolom **ID** (terisi saat export), atau lewat **Name** (tanpa peduli huruf besar) kalau ID kosong. Cocok = update, tidak cocok = data baru. **Tidak pernah menghapus** data yang tidak ada di file. Nama dosen tidak unik, jadi dua dosen bernama sama harus dibedakan dengan ID.
- Kolom yang **tidak ada** di file = nilai lama dipertahankan. Kolom daftar / referensi (Specializations, Lab Type, Sub Major, hari ketersediaan) yang **kosong** = dikosongkan.
- Baris yang menunjuk data di luar wewenang user (mis. mata kuliah interdisiplin prodi lain yang ikut ter-export) **dilewati** dan dilaporkan di `skipped`, bukan error.
- Ketersediaan DLB dosen: satu kolom per hari (`Monday` … `Friday`) berisi rentang jam, mis. `07:30-09:10; 13:00-14:40`; batas rentang harus pas dengan jam mulai / selesai slot.
- **Sel berisi daftar** (Specializations, hari ketersediaan) dipisah titik koma `;`. Setiap item di-trim, jadi `A;B`, `A; B`, dan `A ; B` sama saja; satu item per baris di dalam sel (Alt+Enter) juga boleh. Spasi non-breaking (U+00A0, sering ikut saat copy-paste) juga dibuang. Kalau item yang tidak dikenali mengandung koma, pesan error menyarankan memakai `;`.
- CSV dibaca dengan deteksi pemisah `,` / `;` / tab (Excel berlocale Indonesia memakai `;`) dan encoding UTF-8 / Windows-1252. CSV hasil export memakai UTF-8 + BOM, dan teks berawalan `= + - @` diberi `'` supaya tidak dijalankan sebagai formula.
- Template (`GET /template`) berisi header + baris contoh; versi XLSX punya sheet **Guide** yang menjelaskan tiap kolom, baris contoh, dan aturan pemisah `;`.
- Import ikut terkunci (`409`) saat generate berjalan, sama seperti endpoint tulis lain. Maksimal 5000 baris, file maks 10 MB.

### Firebase bersifat opsional

Bean Firebase (`FirebaseConfig`) hanya diinisialisasi apabila file kredensial JSON-nya tersedia di classpath (`src/main/resources/`). Jika file tidak ditemukan, aplikasi tetap berjalan normal dan fitur push notification otomatis nonaktif.

### Penyajian gambar

Gambar disajikan lewat `GET /api/v1/images/**`, dengan path file di-encode Base64 pada URL lalu di-decode di server untuk dibaca dari filesystem (folder `images/`, sesuai konfigurasi `storage.upload-dir`).

---

## Daftar Endpoint API

Seluruh endpoint menggunakan prefix `${storage.api-prefix}`, default-nya **`/api/v1`**.

| Modul | Base Path | Method Tersedia |
|---|---|---|
| Auth | `/api/v1/auth` | `POST /login`, `POST /logout`, `GET /check` |
| User | `/api/v1/user` | `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}` |
| Category | `/api/v1/category` | `GET /all`, `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}` |
| Course | `/api/v1/course` | `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}`, `PATCH /toggle/{id}/true\|false` |
| Lecturer | `/api/v1/lecturer` | `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}`, `PATCH /toggle/{id}/true\|false` |
| Academic Period | `/api/v1/academicPeriod` | `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}` |
| Blocked Time | `/api/v1/blockedTime` | `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}` |
| Room | `/api/v1/room` | `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}` |
| Lab | `/api/v1/lab` | `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}` |
| Specialization | `/api/v1/specialization` | `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}` |
| Prodi | `/api/v1/prodi` | `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}` |
| SubMajor (BAA, lintas prodi) | `/api/v1/all/submajor` | `GET /{prodiId}`, `GET /{prodiId}/{id}`, `POST /{prodiId}`, `PUT /{prodiId}/{id}`, `DELETE /{prodiId}/{id}` |
| SubMajor (Prodi Admin) | `/api/v1/prodiAdmin/submajor` | `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}` |
| Timeline / Generate | `/api/v1/timeline` | `GET /lectures`, `GET /lectures/{id}`, `GET /lectures/{id}/splits`, `GET /conflicts`, `GET /blockedTimes`, `GET /schedules`, `GET /status`, `PUT /lecture/{id}`, `PUT /lecture/{id}/merge`, `PUT /lecture/{id}/split`, `POST /generate`, `POST /generateComplete`, `POST /stopGenerate` |
| Import / Export | `/api/v1/data` | `GET /{type}/export?format=xlsx\|csv`, `GET /{type}/template?format=xlsx\|csv`, `POST /{type}/import` (multipart `file`) |
| Images | `/api/v1/images` | `GET /**` |
| WebSocket | `/status` | Broadcast status generate secara realtime |

**Edit sesi timeline** (`PUT /lecture/{id}`, `/merge`, `/split`): body `{day, scheduleId, roomId, lecturerId, coLecturerIds?}`. `lecturerId` = dosen utama. `coLecturerIds` opsional: kalau tidak dikirim, dosen pendamping lama dipertahankan; kalau dikirim (boleh `[]`), pendamping diganti persis dengan isi list. Maksimal 3 dosen per sesi, tanpa duplikat, dan dosen utama tidak boleh ada di list (`400`); id yang tidak ada `404`. Hasil split mewarisi dosen yang baru. Respons `dosen` di `GET /lectures` dan `GET /lectures/{id}` kini menyertakan `lecturerId`, dosen utama di urutan pertama. Pengecekan bentrok tetap hanya untuk dosen utama, mengikuti aturan generator.

Detail lengkap request/response tiap endpoint tersedia otomatis di Swagger UI (lihat [Cara Menjalankan](#cara-menjalankan)).

---

## Prasyarat

- **JDK 17**
- **MariaDB 10.11** (atau versi kompatibel)
- **Maven** — opsional, project sudah menyertakan Maven Wrapper (`./mvnw`)
- **Docker & Docker Compose** — opsional, untuk menjalankan lewat container
- Akun **SMTP** (mis. Gmail) untuk fitur email
- File kredensial **Firebase Admin SDK (.json)** — opsional, hanya untuk fitur push notification

---

## Konfigurasi Environment

Konfigurasi dibaca lewat environment variable yang dimuat otomatis dari file `.env` di root project (`spring.config.import=optional:file:.env[.properties]` — fitur native Spring Boot).

Terdapat dua profil environment:
- **`.env`** — untuk kebutuhan **local development**.
- **`.env.prod`** — konfigurasi **production**, digunakan pada proses deploy oleh pipeline Jenkins.

Kedua file ini masuk daftar `.gitignore` dan tidak ikut disertakan ke version control. Gunakan `.env.example` sebagai acuan:

```env
# Database Config
DB_HOST=localhost
DB_PORT=3306
DB_NAME=kuliah
DB_USER=root
DB_PASS=

# Server Config
SERVER_PORT=8080
SERVER_IMAGE_HOST=http://localhost:8080/api/v1/images

# Email Config
SMTP_USER=johndoe@gmail.com
SMTP_HOST=smtp.gmail.com
SMTP_PASS=

# Firebase Config
FIREBASE_CONFIG_NAME=example-firebase-adminsdk.json
```

| Variabel | Keterangan |
|---|---|
| `DB_HOST` | Host database MariaDB (`localhost` untuk lokal, atau nama service Docker) |
| `DB_PORT` | Port MariaDB, default `3306` |
| `DB_NAME` | Nama database (dibuat otomatis jika belum ada — `createDatabaseIfNotExist=true`) |
| `DB_USER` / `DB_PASS` | Kredensial database |
| `DB_ROOT_PASS` | Password root MariaDB, dipakai saat setup container database (bukan dibaca oleh aplikasi Spring Boot) |
| `SERVER_PORT` | Port aplikasi Spring Boot |
| `SERVER_IMAGE_HOST` | Base URL publik untuk endpoint gambar |
| `SMTP_HOST` / `SMTP_USER` / `SMTP_PASS` | Kredensial SMTP |
| `FIREBASE_CONFIG_NAME` | Nama file JSON kredensial Firebase Admin SDK, diletakkan di `src/main/resources/` |

---

## Cara Menjalankan

Backend dapat dijalankan dengan tiga cara: **Maven Wrapper** (development), **build JAR manual**, atau **Docker Compose** (mendekati environment production).

### Opsi A — Development lokal dengan Maven Wrapper

1. Siapkan database MariaDB:
   ```bash
   docker run -d --name mariadb-dev -p 3306:3306 \
     -e MARIADB_ROOT_PASSWORD=root \
     -e MARIADB_DATABASE=kuliah \
     -e MARIADB_USER=root \
     -e MARIADB_PASSWORD=root \
     mariadb:10.11
   ```
2. Salin dan sesuaikan file environment:
   ```bash
   cp .env.example .env
   ```
3. *(Opsional)* Untuk fitur Firebase, letakkan file JSON kredensial di `src/main/resources/` dan set `FIREBASE_CONFIG_NAME` sesuai nama file tersebut.
4. Jalankan aplikasi dari root project:
   - Linux/macOS:
     ```bash
     ./mvnw spring-boot:run
     ```
   - Windows:
     ```cmd
     mvnw.cmd spring-boot:run
     ```
5. Log berikut menandakan aplikasi berhasil berjalan:
   ```
   Server Running On: http://localhost:8080
   Documentation On: http://localhost:8080/swagger-ui
   ```

### Opsi B — Build JAR lalu jalankan manual

```bash
./mvnw clean package -DskipTests
java -jar target/restfulapi-0.0.1-SNAPSHOT.jar
```

File `.env` harus berada di direktori kerja saat menjalankan `java -jar` (umumnya root project), karena dibaca secara relatif terhadap direktori kerja saat runtime.

### Opsi C — Docker Compose

`docker-compose.deploy.yml` menjalankan tiga service: **MariaDB**, **phpMyAdmin**, dan **backend**.

1. Build image aplikasi:
   ```bash
   docker build -t jadwal-api:0.0.1 .
   ```
2. Siapkan file `.env` berisi minimal: `DB_NAME`, `DB_USER`, `DB_PASS`, `SMTP_HOST`, `SMTP_USER`, `SMTP_PASS`, `SERVER_IMAGE_HOST`, `FIREBASE_CONFIG_NAME`.
3. Buat Docker network eksternal yang dirujuk compose file:
   ```bash
   docker network create jadwal-network
   ```
4. Jalankan seluruh service:
   ```bash
   docker compose -f docker-compose.deploy.yml up -d
   ```
5. Akses service:
   - Backend: `http://localhost:8000` (container listen di `8080`, di-mapping ke host port `8000`)
   - phpMyAdmin: `http://localhost:8081`
   - MariaDB: port `3306`

> Untuk fitur generate jadwal berfungsi penuh, service `startgenerate-service` (lihat [Arsitektur](#generate-jadwal-didelegasikan-ke-service-komputasi-terpisah)) perlu dijalankan terpisah dan tergabung dalam Docker network yang sama (`jadwal-network`), dengan nama service persis `startgenerate-service` pada port `8082`.

### Verifikasi Server

| Kebutuhan | URL |
|---|---|
| Health check | `GET http://localhost:<port>/actuator/health` |
| Swagger UI | `http://localhost:<port>/swagger-ui` |
| OpenAPI JSON | `http://localhost:<port>/v3/api-docs` |
| WebSocket status | `ws://localhost:<port>/status` |

### Autentikasi untuk Mencoba API

1. `POST /api/v1/auth/login`:
   ```json
   { "username": "namauser", "password": "passwordnya" }
   ```
   Response berisi `token` (session token).
2. Sertakan header berikut pada endpoint yang membutuhkan login:
   ```
   Token: <token-dari-login>
   ```
3. Di Swagger UI, klik **Authorize** lalu masukkan token (skema keamanan `TokenAuth`, dikirim sebagai header `Token`, bukan `Authorization: Bearer`).

> Kalau database belum punya Super Admin aktif, seeder otomatis membuat akun `superadmin` dengan password **sementara** `superadmin`. **Segera ganti password-nya** setelah login pertama (`PUT /api/v1/user/{id}`). Seeder tidak pernah mengubah akun Super Admin yang sudah ada.

---

## Testing

```bash
./mvnw test
```

Cakupan test (350 test):

| Jenis | Folder | Isi |
|---|---|---|
| Unit | `dto/` | Validasi semua DTO (user, course, lecturer, nama, timeline, login, room, category, academic period) |
| Unit | `service/` | Auth (termasuk sesi user terhapus), User, Course, Category, Room, Specialization, `ScheduleService` (hitungan slot, lab = 3 slot), `TimelineConflictService` (bentrok & overflow), `FreeTableService` (state machine generate, recovery setelah restart) |
| Unit | `transfer/` | Pembaca/penulis XLSX & CSV, parsing nilai sel, pencocokan ID/nama, rentang jam DLB |
| Unit | `util/`, `controller/` | `FixedCategory`, `HTTPCode`, password hasher, error page JSON |
| Feature (MockMvc) | `feature/` | Semua controller: Auth, User, Category, Prodi, Academic Period, Sub Major (2 endpoint), Course, Lecturer, Room, Lab, Specialization, Image (keamanan path), Timeline baca / edit / merge / split / generate, import-export, lock tulis saat generate |
| Integration (HTTP sungguhan) | `integration/` | Siklus hidup Category & Room lewat server sungguhan |
| Smoke | `JadwalApplicationTests` | Context start, slot jadwal & free_tables ter-seed, handler import/export terdaftar |

Menulis test baru:

- Feature test cukup `extends FeatureTestSupport` (`support/`): transaksi di-rollback per test, helper `getAs / postAs / putAs / patchAs / deleteAs(token, url, body)` yang flush + clear persistence context sebelum & sesudah request (assertion membaca isi database sungguhan).
- Data dibuat lewat bean `TestData` (`@Autowired TestData data`): user + token, kategori/prodi, kategori tetap, course, lecturer, room, lab, spesialisasi, sub major, sesi timeline, `activateTimeline`, `setGenerating`.
- Test yang tidak transaksional (integration, `TimelineGenerationFeatureTest`) wajib membersihkan datanya sendiri di `@AfterEach`.

Seluruh test berjalan di atas database **H2 in-memory** (`src/test/resources/application.properties`), sehingga tidak memerlukan koneksi MariaDB. Setiap Spring context mendapat database sendiri (`jdbc:h2:mem:testdb-${random.uuid}`), jadi context yang dibuat belakangan (mis. dengan `@MockBean`) tidak men-drop schema context lain.

Tanpa JDK lokal, test bisa dijalankan dengan image Maven yang sama dengan `Dockerfile`:

```bash
docker run --rm -v "$PWD":/app -w /app maven:3.9.6-eclipse-temurin-17 mvn -B test
```

---

## CI/CD

Pipeline (`Jenkinsfile`) menjalankan tahapan: **Checkout → Test (`mvn test`) → Build Docker Image → Simpan image sebagai `.tar.gz` → Transfer via SCP/SSH → Deploy dengan `docker-compose.deploy.yml`**. Pipeline ini mengasumsikan tersedianya Jenkins credential `jadwal-env-file` (isi `.env.prod`) dan `jadwal-host-ssh` (SSH key ke server deploy). File `jenkins-docker-compose.yaml` digunakan untuk menjalankan server Jenkins itu sendiri, bukan bagian dari aplikasi backend.

---

## Roadmap

- [x] Seeder otomatis untuk membuat akun **Super Admin pertama** saat aplikasi pertama kali dijalankan.
- [ ] Dokumentasi/setup terpisah untuk service komputasi penjadwalan (`startgenerate-service`).

---

## Skema Database

Skema tabel mengikuti definisi entity JPA pada `src/main/java/com/jadwal/restfulapi/model/` (`spring.jpa.hibernate.ddl-auto=update`), tanpa file migrasi SQL terpisah. Entity utama: `Category`, `Course`, `CourseSchedule`, `CourseSpecialization`, `FreeTable`, `LabGroup`, `LabSpecialization`, `Lecture`, `LectureLecturer`, `Lecturer`, `LecturerSchedule`, `LecturerScheduleTime`, `LecturerSpecialization`, `Room`, `Schedule`, `Session`, `Specialization`, `SubMajor`, `TimelineGeneration`, `User`.
