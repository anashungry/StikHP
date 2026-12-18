StikHP v1
APK HP jadi stik game PC, opsi Bluetooth atau WiFi, layout bisa custom.

ISI ZIP
- Project Android (Kotlin, min Android 9)
- server/StikHP_Server_v1.pyw untuk mode WiFi
- .github/workflows/build.yml untuk compile APK online gratis

CARA JADI APK TANPA ANDROID STUDIO
1. Ekstrak zip ini.
2. Buat repo baru di GitHub.
3. Upload ISI folder StikHP_v1 ke repo itu. Jangan upload zipnya.
   Pastikan folder .github ikut terupload.
4. Buka tab Actions di GitHub.
5. Pilih Build APK, klik Run workflow.
6. Tunggu sampai hijau.
7. Download artifact StikHP-APK, ekstrak, dapat app-debug.apk.
8. Install app-debug.apk ke HP.

Kalau punya Android Studio, folder ini juga bisa dibuka langsung lalu Run.

MODE BLUETOOTH (HP SAJA)
1. Buka StikHP, pilih Bluetooth.
2. Tekan Sambung, izinkan Bluetooth, izinkan terlihat / discoverable.
3. Di PC buka Settings Bluetooth, Add device.
4. Cari nama StikHP, pairing.
5. Kalau status di HP sudah terhubung, tes di game / joy.cpl di Windows.

Catatan: tidak semua HP support Bluetooth HID.
Kalau gagal daftar HID, itu batas HP, bukan layoutnya. Pakai mode WiFi.
Mode Bluetooth terbaca sebagai gamepad DirectInput di Windows.
Sebagian game lama cocok, game yang wajib XInput lebih cocok mode WiFi.

MODE WIFI (JADI STIK XBOX)
1. Di PC install ViGEmBus sekali saja.
2. Di CMD jalankan: pip install vgamepad
3. Jalankan StikHP_Server_v1.pyw.
4. Catat IP PC yang muncul di server.
5. HP dan PC sambung WiFi yang sama.
6. Di HP pilih WiFi, isi IP PC, tekan Sambung.
7. Izinkan Python di Windows Firewall kalau diminta.

CUSTOM LAYOUT
1. Tekan Edit.
2. Geser tombol bebas.
3. Tap tombol untuk pilih, lalu Ukuran - / Ukuran +.
4. Sembunyi / Tampil untuk hapus atau munculkan tombol.
   Tombol sembunyi tetap kelihatan pudar khusus di mode Edit.
5. Reset untuk balik default.
6. Selesai, layout otomatis tersimpan.

TOMBOL
ABXY, LB RB, LT RT, BACK START, L3 R3, D-Pad, analog kiri, analog kanan.
LT RT di mode WiFi jadi trigger analog Xbox.
Di mode Bluetooth LT RT jadi trigger plus tombol.

TROUBLESHOOTING
- Bluetooth tidak muncul: tekan Sambung lagi, pastikan discoverable diizinkan.
- Bluetooth gagal HID: HP tidak support, pakai WiFi.
- WiFi paket 0: cek IP, satu WiFi yang sama, firewall, server jalan.
- Game tidak baca Bluetooth: coba mode WiFi, karena itu XInput Xbox.
- Tombol nyangkut: tutup buka lagi aplikasi, atau Reset stik di server.
