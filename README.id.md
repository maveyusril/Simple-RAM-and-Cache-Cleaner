# GameSpace

**GameSpace ala ponsel gaming untuk HP Android yang sudah root.** Saat game berjalan, geser dari tepi layar untuk membuka statistik FPS / CPU / GPU langsung, mode performa, filter layar, crosshair, alat cepat, dan jendela mengambang. Modul Magisk / KernelSU yang siap di-flash.

🌐 [English](README.md) · **Bahasa Indonesia**

> [!WARNING]
> **DWYOR (Do With Your Own Risk / risiko ditanggung sendiri).** GameSpace tidak pernah mengubah file game, tetapi game online tetap bisa menganggapnya aplikasi pihak ketiga dan akun bisa terkena banned. Lihat [Keamanan](#keamanan--risiko-banned).

## Fitur
- **Statistik langsung**: FPS, CPU, GPU, RAM, baterai, dan suhu di panel, plus Mini HUD opsional.
- **Mode performa** (Default ROM, Eco, Balance, Perf+) dengan **profil per-app**, untuk chipset apa pun.
- **Floating Window**: jalankan app apa pun di jendela yang bisa diubah ukurannya di atas game.
- **Alat layar**: pengubah refresh rate, filter warna (Eye+, Night Vision, dll.), crosshair, Jet HUD.
- Kontrol **touch sampling rate** pada HP yang driver sentuhnya mengizinkan (hanya tampil jika didukung).
- **Quick Tools**: screenshot, rekam layar, bersihkan RAM, Dual Internet, opsi SIM, Bypass Charging, dan lainnya.
- **Tiga tema panel**: Default, Liquid Glass "Aurora", dan Ego+.
- Semua yang diubah mode game dikembalikan saat Anda keluar dari game. Hemat baterai: tidak ada yang berjalan saat tidak ada game yang terbuka.

## Persyaratan
- **Root**: Magisk atau KernelSU (sebagian besar fitur membutuhkannya).
- **Android 8.0+**. Opsi SIM butuh Android 11+; blur latar dan warna Material You butuh Android 12+.

## Instalasi
1. Di Magisk / KernelSU: **Modul → Pasang dari penyimpanan**, pilih zip, lalu **reboot** (wajib).
2. Buka **GameSpace** (laci aplikasi, atau tekan **Action** pada modul).
3. Berikan izin yang diminta layar utama (root, akses penggunaan, tampil di atas aplikasi lain, Jangan Ganggu, pengaturan aman).
4. Tambahkan game Anda, pilih tema panel. Selesai.

## Cara pakai
Saat game berjalan, ada garis merah tipis di tepi layar. **Geser ke dalam (atau ketuk)** untuk membuka panel. Tutup dengan ✕. Tombol ⓘ menampilkan peringatan keamanan.

## Mode performa (root)
Pilih mode di kartu **PERFORMANCE** pada panel, lewat ubin Quick Tools **Performance** (ketuk = mode berikutnya), atau di aplikasi pada *Mode game → Mode performa bawaan*.

| Mode | Fungsi |
| --- | --- |
| **Default** | Tidak mengubah apa pun. Apa yang diubah suatu mode dikembalikan. |
| **Eco** | Frekuensi maksimum CPU / GPU diturunkan: HP lebih dingin, bermain lebih lama. |
| **Balance** | Tanpa batas, tidak ada yang dikunci: CPU / GPU berjalan bebas dengan governor dinamis. |
| **Perf+** | Governor performance dan batas bawah GPU dinaikkan. Paling cepat, tetapi lebih hangat; kernel tetap melakukan throttle bila perlu. |

**Profil per-app** (*Mode game → Profil performa*): beri app apa pun modenya sendiri, atau **Global** untuk mengikuti mode bawaan. Game memakai modenya selama seluruh sesi; app lain mendapatkannya saat sedang dibuka. *Follow global* ikut berubah bersama mode global; *Default ROM Performance* tidak pernah diubah.

Bekerja di semua chipset (Snapdragon, MediaTek, Exynos, Tensor, Unisoc): cluster CPU dan GPU dideteksi otomatis, batasnya berupa persentase dari kemampuan hardware, nilai asli dikembalikan setelahnya, dan batas thermal tidak dilawan. Jika perangkat tidak menyediakan kontrol yang bisa dipakai, panel memberi tahu.

## Touch sampling rate (root)
Pakai ubin Quick Tools **Touch Sampling Rate** (ketuk = rate berikutnya) atau *Mode game → Touch sampling rate* di aplikasi. Rate diterapkan selama game berjalan, dan nilai bawaan ROM dikembalikan saat Anda keluar.

Android tidak punya antarmuka sentuh yang seragam: setiap driver sentuh berbeda. Karena itu GameSpace menanyakan kontroler sentuh HP Anda apa yang ditawarkannya dan **hanya menampilkan yang benar-benar bisa dilakukan**. Pada HP yang tidak bisa dikontrolnya, ubin tidak muncul dan aplikasi menulis "Tidak didukung". Setiap perubahan dibaca ulang dari driver, dan yang diabaikan driver dilaporkan, bukan dianggap berhasil.

| HP Anda | Yang didapat |
| --- | --- |
| OnePlus / OPPO / Realme (node `/proc/touchpanel/game_switch_enable`) | Default ROM, **Max** (mode game touch / high polling milik ROM) |
| Xiaomi / Redmi / POCO yang kernelnya punya `touch_dev/bump_sample_rate` | Default ROM, **Max** (saklar high touch polling) |
| Driver yang Anda tambahkan sendiri (di bawah) | Default ROM dan **120 / 240 / 360 / 480 Hz / Max** yang didefinisikan profil Anda |

**Max** adalah rate tertinggi yang ditawarkan kontroler sentuh (2160-2560 Hz pada panel yang mengiklankannya), bukan angka tetap. 120-480 Hz hanya bisa dipilih jika driver memang membiarkan rate dipilih, dan itu berbeda di tiap HP, sehingga opsi tersebut baru muncul jika ada profil untuk driver Anda yang mendefinisikannya.

**Tambahkan HP Anda.** Buat `/data/adb/gamespace/touch_profiles.conf`, satu profil per baris, `nama|node|preset=nilai,...|perintah sebelum menulis (opsional)`:
```
mydevice|/proc/touchscreen/tp_report_rate|120=0,240=1,480=3,max=4|echo 0 > /proc/touchscreen/play_game
```
Preset yang dikenal: `120 240 360 480 max`. Node yang tidak bisa dibaca juga butuh entri `default=<nilai>` agar nilai aslinya bisa dikembalikan. Pemetaan ini khusus untuk driver Anda: periksa dulu sebelum dipakai (pemetaan yang salah bisa membuat sentuhan aneh; pilih Default atau reboot untuk membatalkannya). *Simpan diagnostik FPS / GPU* mencantumkan node sentuh HP Anda di bagian "touch sampling rate"; kirim file itu saat meminta HP Anda ditambahkan.

## Floating Window (root)
Buka dock di samping panel, pilih app Anda, ketuk ikonnya: app terbuka di jendelanya sendiri. Seret pil tengah untuk memindahkan, seret titik untuk mengubah ukuran, ketuk titik untuk Kembali, geser ke atas pada pil untuk menutup.
- **Suara voice chat game tetap terdengar**: app mengambang tidak bisa mengambil audio focus selama jendelanya terbuka, jadi suara teman di voice chat game tidak terputus. Beberapa pemutar tidak mau memutar tanpa focus: matikan lewat *Jaga suara voice chat game*.
- **Mode sidebar**: handle tepi hanya membuka dock, tanpa perlu game, untuk multitasking sehari-hari.
- **Hentikan aplikasi saat jendelanya ditutup** (mati secara bawaan), dengan daftar *Jangan hentikan aplikasi ini*.

Pengaturannya ada di layar utama pada **Jendela Mengambang**.

## Quick Tools
Urutkan atau sembunyikan di **Panel & HUD → Quick Tools**.

Notification Alert · Block heads-up · Bypass Charging · Clean RAM · Color Inversion · Do Not Disturb · Dual Internet · Gesture Guard · Keep Screen On · Microphone · Performance Mode · Record · Screenshot · Sniper Scope · Simcard Options · Touch Sampling Rate

Beberapa yang perlu dijelaskan:
- **Dual Internet**: menjaga data seluler tetap terhubung saat Wi-Fi aktif, jadi jika Wi-Fi putus langsung berpindah ke data seluler. Kedua koneksi tidak digabung.
- **Simcard Options**: Default (kedua SIM), hanya SIM 1, atau hanya SIM 2. Berguna saat dua SIM aktif mengganggu sinyal dan membuat ping tinggi. Hanya untuk ponsel dual-SIM.
- **Microphone**: mute di seluruh sistem, termasuk voice chat game.
- **Sniper Scope**: butuh layanan aksesibilitas GameSpace.
- **Bypass Charging** (root): menghentikan pengisian baterai sementara charger tetap menyuplai daya ke ponsel. Ada juga ubinnya di pengaturan cepat Android, dan ikon di bagian atas panel saat aktif. Saklar kernel berbeda di tiap perangkat, jadi GameSpace mencoba daftar saklar yang dikenal; jika tidak ada yang berhasil, muncul pesan. Bypass yang dinyalakan di dalam game berakhir saat Anda keluar, dan reboot mereset-nya. Untuk perangkat yang belum ada di daftar, lihat [File opsional](#file-opsional).

## File opsional
Di `/data/adb/gamespace/` (tidak ada yang wajib):
- `perf.conf`: menyetel mode performa (sintaks shell, satu per baris): `ECO_BIG_PCT`, `ECO_LITTLE_PCT`, `ECO_GPU_PCT`, `BAL_GOV`, `PERF_GOV` (misalnya `schedutil` untuk Perf+ yang lebih jinak), `PERF_MIN_PCT`, `PERF_GPU_MIN_PCT`.
- `touch_profiles.conf`: tambahkan driver sentuh HP Anda, lihat [Touch sampling rate](#touch-sampling-rate-root).
- `bypass_nodes.conf`: saklar Bypass Charging milik Anda sendiri, satu per baris: `path|nilai_untuk_bypass|nilai_untuk_normal`, misalnya `/sys/class/power_supply/battery/charging_enabled|0|1`.

## Pemecahan masalah
- **FPS atau GPU tampil `--`**: buka game, buka panel, ketuk *Simpan diagnostik FPS / GPU*, lalu kirim `Download/GameSpace-diag.txt` bersama laporan Anda.
- **Fitur tidak berfungsi**: reboot sekali setelah flash, dan pastikan root serta izin di layar utama sudah diberikan.
- **Filter tidak berpengaruh**: beberapa ROM mengabaikan color matrix yang dipakainya.
- **Tidak ada ubin Touch Sampling Rate**: driver sentuh HP Anda belum dikenal, lihat [Touch sampling rate](#touch-sampling-rate-root). Rate bisa turun lagi setelah layar mati; GameSpace menerapkannya ulang otomatis.
- **Gesture guard tidak berpengaruh**: beberapa ROM OEM mengabaikan pengaturan itu.
- **App mengambang jadi tidak bersuara**: matikan *Jaga suara voice chat game*.
- **Keyboard tidak muncul di app mengambang**: ketuk kolom teks sekali lagi; jika masih terjadi, kirim file diagnostik yang diambil saat itu terjadi.
- **Teman di voice chat masih terputus**: kirim file diagnostik yang diambil saat itu terjadi.

## Bahasa
English, Bahasa Indonesia, 简体中文, Русский, हिन्दी, Español. Mengikuti bahasa sistem; bisa juga dipilih di aplikasi.

## Keamanan & risiko banned
Modul ini hanya mengubah sistem Android dan tidak pernah mengubah file game. Bermain game online dengan GameSpace tetap berisiko banned: modul ini bisa terdeteksi atau dianggap aplikasi pihak ketiga. Lanjutkan dengan risiko Anda sendiri.

Untuk mengurangi risiko (tanpa jaminan):
- Matikan **Crosshair** dan **Display Filter** di game online kompetitif.
- Sembunyikan GameSpace dengan modul Zygisk **HMA OSS**. Jauh lebih aman, tetapi risikonya rendah, bukan nol.
- Uji dulu di **akun cadangan selama 3-7 hari** sebelum memakai akun utama. Menurut pengalaman pembuatnya, menyembunyikan GameSpace dengan HMA OSS menjaga akunnya tetap aman, tetapi tidak ada jaminan.

**DWYOR.** Pembuat tidak bertanggung jawab atas apa pun yang terjadi pada akun atau perangkat Anda.

## Kredit
Pembuat: **MaveYusril**
