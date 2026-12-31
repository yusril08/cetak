# Cetak

Aplikasi Android kecil yang menambahkan tombol **Cetak** ke menu berbagi.

Bagikan situs web, foto, PDF, atau teks dari aplikasi apa pun → pilih **Cetak** → lalu:

- **Cetak ke Epson** — mengirim dokumen lewat IPP ke antrean CUPS
  (bawaan: `Epson-L3210` di `192.168.1.21:631`, alamat bisa diubah di aplikasi), atau
- **Simpan PDF** — menyimpan hasilnya ke folder `Download/Cetak/`.

Untuk situs web, halaman dibuka di WebView (bisa digulir/login dulu), lalu
di-render setinggi isi halaman penuh dan dibagi menjadi halaman-halaman A4,
jadi tidak kepotong sebatas yang tampil di layar.

## Fitur

- Target berbagi untuk link situs web, teks, gambar (termasuk banyak gambar), dan PDF
- Render situs web satu halaman penuh ke PDF A4 multi-halaman
- Cetak langsung ke printer CUPS/IPP di jaringan lokal, tanpa layanan print Android
- Simpan sebagai PDF ke `Download/Cetak/`
- Pilihan jumlah salinan
- Alamat printer bisa diubah di aplikasi

## Build

Butuh JDK 17 dan Android SDK (build-tools 34, platform android-34).
Sesuaikan `JAVA_HOME`/`ANDROID_HOME` di `build.sh` bila perlu, lalu:

```bash
bash build.sh          # versionCode 1, versionName 1.0
bash build.sh 4 1.3    # versionCode & versionName tertentu
```

Hasilnya `Cetak.apk`, ditandatangani dengan keystore lokal yang dibuat
otomatis saat build pertama (`cetak.keystore`, tidak ikut di repo).

## Catatan

- HP dan printer/STB harus berada di jaringan Wi-Fi yang sama untuk mencetak.
- Situs yang butuh login mungkin tampil berbeda karena WebView aplikasi tidak
  membawa sesi login browser; login langsung di dalam aplikasi bila perlu.
- Package: `id.senja.cetak`, minSdk 26, targetSdk 34.
