# Simple Ram and Cache Cleaner

[English](README.md) | **Bahasa Indonesia**

Module Magisk / KernelSU sederhana untuk membersihkan RAM dan cache aplikasi, dengan WebUI Material Design 3, informasi perangkat, pengganti render engine, dan whitelist aplikasi.

> Gunakan module ini sebelum sesi bermain game untuk melapangkan RAM.

Author: **MaveYusril**

## Tangkapan layar

<p align="center"><img src="screenshots/01-module-manager.png" width="520" alt="Module di manager root"><br><sub>Module di manager root</sub></p>

<table>
  <tr>
    <td align="center"><img src="screenshots/02-ram-device-info.png" width="230" alt="Penggunaan RAM dan informasi perangkat"><br><sub>Penggunaan RAM dan informasi perangkat</sub></td>
    <td align="center"><img src="screenshots/03-clean-actions.png" width="230" alt="Kill Apps, Kill & Force Stop Apps, dan Clear Apps Cache"><br><sub>Kill Apps, Kill & Force Stop Apps, dan Clear Apps Cache</sub></td>
    <td align="center"><img src="screenshots/04-render-engine-options.png" width="230" alt="Render engine dan opsi"><br><sub>Render engine dan opsi</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="screenshots/05-whitelist.png" width="230" alt="Whitelist"><br><sub>Whitelist</sub></td>
    <td align="center"><img src="screenshots/06-force-stop-confirm.png" width="230" alt="Konfirmasi force stop"><br><sub>Konfirmasi force stop</sub></td>
    <td align="center"><img src="screenshots/07-result-force-stop.png" width="230" alt="Hasil setelah Kill & Force Stop"><br><sub>Hasil setelah Kill & Force Stop</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="screenshots/08-result-clear-cache.png" width="230" alt="Hasil setelah Clear Apps Cache"><br><sub>Hasil setelah Clear Apps Cache</sub></td>
  </tr>
</table>

## Fitur

- **Kill Apps**: aplikasi dihentikan sementara, tetapi dapat berjalan lagi nanti.
- **Kill & Force Stop Apps**: aplikasi tetap berhenti sampai perangkat dihidupkan ulang atau kamu membukanya secara manual.
- **Clear Apps Cache**: menghapus cache semua aplikasi, termasuk yang ada di whitelist. Akun dan data aplikasi tidak dihapus.
- **Whitelist**: pilih aplikasi yang tidak boleh di-kill atau di-force stop. Whitelist bawaan (manager root, terminal, WhatsApp, Discord, dll.) ditambahkan saat pertama kali dipasang.
- **Selalu dilindungi**: aplikasi yang sedang dibuka, launcher, keyboard, layanan aksesibilitas, notification listener, dan manager root tidak akan disentuh.
- **Informasi perangkat**: nama perangkat, chipset (nama prosesor), GPU, RAM, kapasitas penyimpanan ROM, versi Android, dan render engine yang sedang aktif.
- **Pengganti render engine**: Default, Vulkan, OpenGL, SkiaVK, SkiaGL, dan ANGLE.
- **Opsi**: drop page cache setelah membersihkan RAM, serta opsional menyertakan aplikasi sistem yang ter-update (komponen inti sistem tetap dilindungi).
- **Tombol Action**: menjalankan *Kill Apps* cepat langsung dari daftar module.
- **WebUI multi-bahasa**: English (US, bawaan), Bahasa Indonesia, Mandarin, Rusia, Hindi, dan Spanyol.

## Persyaratan

- Magisk v20.4 atau lebih baru, atau manager berbasis KernelSU yang mendukung WebUI (KernelSU, KernelSU Next, SukiSU, dll.).
- Akses root.

Diuji di KowSU `35222-5` (manager `v3.3.0-101-g9e5e33a2`). Perangkat dan ROM lain belum diuji, jadi mohon laporkan hasilnya.

## Instalasi

1. Unduh file `.zip` terbaru dari halaman [Releases](../../releases).
2. Buka manager root, masuk ke **Modules**, lalu pasang zip-nya.
3. Reboot jika diminta oleh manager.
4. Buka **WebUI** module dari daftar module.

## Cara pakai

| Tombol | Fungsi |
| --- | --- |
| Kill Apps | Menghentikan proses latar belakang semua aplikasi di luar whitelist. |
| Kill & Force Stop Apps | Force stop semua aplikasi di luar whitelist. Notifikasi aplikasi yang dihentikan bisa tertunda. |
| Clear Cache | Menghapus cache semua aplikasi, whitelist diabaikan. |
| Change Render Engine | Menerapkan render engine yang dipilih. Aktif penuh setelah reboot. |

Masukkan aplikasi yang kamu butuhkan (pesan, pemutar musik, alarm) ke tab **Whitelist** sebelum memakai *Kill & Force Stop*.

## Catatan render engine

- Perubahan disimpan dan berlaku penuh setelah reboot.
- **Pengaman boot:** jika perangkat gagal selesai booting dengan render engine baru lalu kamu restart paksa, module otomatis kembali ke **Default** pada boot berikutnya.
- **Default** menghapus pengaturan dari module, sehingga nilai bawaan ROM dipakai lagi.
- ANGLE hanya bekerja jika ROM menyertakan driver ANGLE.
- Render engine hanya mengubah cara Android menggambar UI sistem dan aplikasi. Game memakai API grafisnya sendiri, yang biasanya dipilih di setelan grafis dalam game.

## File dan data

- Pengaturan dan whitelist disimpan di `/data/adb/simple_ram_cleaner` dan tetap ada saat module diperbarui.
- Menghapus module akan ikut menghapus folder tersebut.

## Peringatan

Module ini mengubah perilaku sistem. Force stop dapat menunda atau menghentikan notifikasi dan alarm aplikasi sampai kamu membukanya lagi. Mengganti render engine dapat menimbulkan glitch grafis di sebagian ROM. Gunakan dengan risiko sendiri, dan siapkan cara menonaktifkan module (misalnya Safe Mode) jika terjadi masalah.

## Lisensi

Dirilis di bawah [Lisensi MIT](LICENSE).
