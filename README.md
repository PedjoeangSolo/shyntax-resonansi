# Shyntax Resonansi

Aplikasi Android untuk memutar audio lokal dan mengekspor video visualizer yang mengikuti audio. Proyek ini terinspirasi oleh [Avee Open Player 1.0.34](https://github.com/Azy-Kun/AveeOpenPlayer_1.0.34) dan menggunakan implementasi serta antarmuka baru.

## Mulai

1. Instal APK debug pada perangkat Android 6.0 atau lebih baru.
2. Tekan **+ Audio**, lalu pilih satu atau beberapa file dari pemilih file Android.
3. Gunakan kontrol untuk menjeda, mencari posisi, berpindah trek, mengacak, atau mengulang.
4. Ketuk trek dalam **Antrean** untuk memutarnya. Ketuk **×** untuk menghapusnya dari antrean.

Antrean dan posisi terakhir disimpan di perangkat jika penyedia file memberikan izin yang persisten. Pemutaran tetap berjalan di latar belakang, dengan kontrol di notifikasi, layar kunci, dan headset. **Timer tidur** menjeda pemutaran setelah 15, 30, atau 60 menit. **Equalizer** mengatur suara pemutaran dengan equalizer bawaan perangkat; pengaturannya tersimpan dan tidak diterapkan pada MP4 yang diekspor.

**Pustaka musik** menampilkan musik di perangkat menurut folder, album, artis, dan genre. Android akan meminta izin akses musik saat pertama kali dibuka.

**Playlist** menyimpan antrean dengan sebuah nama. Playlist bisa diputar (mengganti antrean), ditambahkan ke antrean, atau dihapus.

**Gambar latar** memasang gambar sendiri di belakang visualizer, pada pratinjau dan MP4, dengan tiga tingkat keredupan. Gambar ini tidak ikut dalam preset yang dibagikan maupun draf ekspor.

Ketuk visualizer atau tombol **Layar penuh** untuk menampilkannya memenuhi layar; layar tetap menyala dan ketuk lagi untuk keluar.

## Preset visualizer

Buka **Kelola preset → Buat preset**. Beri nama preset dan pilih gaya **Spektrum**, **Gelombang**, **Orbit**, **Pulsar** (sampul bundar yang berdenyut mengikuti bass), **Cermin**, atau **Partikel**. Atur warna visualizer (termasuk **Pelangi** dan rona kustom), latar, sensitivitas, ukuran, ketebalan, dan kehalusan gerak sambil melihat pratinjau. Tekan **Simpan dan gunakan** untuk menerapkannya. Buka lagi **Kelola preset** untuk menggunakan, mengedit, atau menghapus preset yang tersimpan.

Untuk berbagi, pilih preset yang tersimpan lalu tekan **Bagikan preset**. Android membuka menu berbagi untuk file JSON. Penerima dapat memakai **Kelola preset → Impor preset** untuk menyimpan dan menerapkannya. File berbagi berisi pengaturan visualizer. Sampul dan judul dipilih untuk masing-masing ekspor.

## Ekspor MP4

1. Terapkan preset yang ingin digunakan.
2. Tekan **Ekspor MP4**, pilih audio dari antrean, lalu tekan **Lanjut**.
3. Pilih kualitas **720p** atau **1080p**. Perkiraan ukuran berubah saat kualitas atau durasi potongan berubah. Pilih rasio **9:16**, **1:1**, atau **16:9**. Pratinjau menyesuaikan dengan rasio yang dipilih.
4. Buka **Edit layer** untuk memilih gambar sampul atau menampilkan judul. Pilih layer yang ingin diatur, geser posisinya di pratinjau, lalu sesuaikan ukuran dan transparansi dengan penggeser. Tekan **Terapkan layer** untuk kembali ke pengaturan ekspor.
5. Geser titik **Mulai** dan **Akhir** untuk memotong audio. Tekan **Putar pratinjau** untuk mendengarkan bagian yang dipilih sambil melihat visualizer.
6. Tekan **Mulai ekspor**. Setelah video siap, tekan **Simpan MP4** dan pilih lokasi penyimpanan.

Pengaturan ekspor terakhir tersimpan otomatis sebagai satu draf. Buka **Ekspor MP4 → Lanjutkan draf** untuk memulihkan trek, potongan, preset, rasio, resolusi, sampul, judul, dan posisi layer. Perkiraan ukuran berasal dari durasi dan bitrate target; ukuran file dapat berbeda sesuai encoder.

Resonansi memproses bagian audio yang dipilih dan membuat MP4 30 fps, dengan video H.264 dan audio AAC. Proses menggunakan encoder perangkat dan penyimpanan sementara. Biarkan aplikasi tetap terbuka saat ekspor berlangsung.

## Pengembangan

Buka folder proyek di Android Studio dengan Android SDK Platform 35, Build Tools 35.0.0, dan JDK 17 atau 21.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

APK debug tersedia di `app/build/outputs/apk/debug/app-debug.apk`. Untuk menguji hasil ekspor pada emulator atau perangkat yang terhubung, jalankan `./gradlew :app:connectedDebugAndroidTest`. Tes memotong sinyal uji WAV, MP3, dan M4A, lalu mengekspor ketiga rasio ke MP4 dan memeriksa resolusi tampilan, durasi, trek H.264 dan AAC, serta posisi dan transparansi layer pada frame video yang didekode. Tes juga memeriksa ekspor dan impor file preset.

`VisualizerRenderer` menggambar preset yang sama untuk pratinjau dan ekspor. `ExportTimeline` merekam data visual pada interval frame video dari PCM. `VideoExport` mengatur analisis audio, pembuatan MP4 melalui Media3 Transformer, dan penyimpanan melalui pemilih file Android.
