# Mock GPS Tester

Aplikasi Android untuk menguji aplikasi berbasis GPS: memberi lokasi palsu (diam atau bergerak) dan mengubah tanggal/waktu sistem (khusus HP yang di-root).

## Build
1. Ekstrak zip, lalu buka folder `MockGPS` di **Android Studio** (versi Ladybug 2024.2 atau lebih baru) lewat File → Open.
2. Tunggu Gradle sync selesai. Kalau muncul pesan bahwa Gradle wrapper belum ada, ikuti saran Android Studio (Gradle 8.9).
3. Sambungkan HP (USB debugging aktif), lalu klik **Run ▶**. Bisa juga lewat Build → Build APK(s) untuk mendapatkan file APK.

## Menyiapkan HP
1. Aktifkan **Developer Options**: Settings → About phone → ketuk **Build number** 7 kali.
2. Buka Developer Options → **Select mock location app** → pilih **Mock GPS Tester**.
   Tombol "Buka Developer Options" di aplikasi langsung membawa ke sana.
3. Beri izin lokasi dan notifikasi saat diminta.

## Pemakaian
- **Memilih lewat peta:** pilih "titik awal" atau "titik tujuan", lalu ketuk peta. Koordinat terisi otomatis. Saat berjalan, ikon posisi palsu ikut bergerak di peta. Peta (OpenStreetMap) butuh koneksi internet.
- **Diam di satu titik:** isi latitude/longitude, lalu tekan **Mulai**.
- **Bergerak:** centang "Simulasi bergerak", isi titik tujuan dan kecepatan (km/jam). Posisi bergerak lurus setiap 1 detik dan berhenti setelah sampai tujuan.
- **Berhenti:** tekan **Berhenti**. Test provider dilepas dan lokasi asli kembali dipakai.

Lokasi dikirim ke provider `gps` dan `network`. Aplikasi yang memakai Fused Location (Google Play Services) biasanya ikut menerima lokasi palsu ini.
Lokasi palsu ditandai `isMock` / `isFromMockProvider = true`, jadi bisa juga dipakai untuk menguji deteksi mock di aplikasi Anda.

## Tanggal & waktu
- **Tanpa root:** tekan **Pengaturan Tanggal & Waktu**, matikan "Otomatis", lalu atur manual.
- **Dengan root:** isi tanggal dan jam, lalu tekan **Terapkan (root)**. Aplikasi mematikan waktu otomatis dan menjalankan `date`. Tekan **Kembalikan waktu otomatis** setelah selesai menguji.

Catatan: aplikasi Android biasa tidak bisa mengubah jam sistem tanpa root, karena izin `SET_TIME` hanya diberikan ke aplikasi sistem.
