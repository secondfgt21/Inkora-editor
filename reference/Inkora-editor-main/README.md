# Inkora Studio V5

Editor webtoon statis dalam bahasa Indonesia. Semua pemrosesan gambar, huruf dan naskah berjalan di browser. Aplikasi tidak mengirimkan materi yang diimpor ke server dan tidak memerlukan token, model bahasa, atau instalasi Node.js.

## Menayangkan di GitHub Pages

1. Ekstrak ZIP. Untuk versi kode terpisah, buka folder `source`. Buat repositori GitHub. Untuk alamat utama, gunakan nama `username.github.io` sesuai nama akunmu. Untuk alamat proyek, gunakan nama seperti `inkora`.
2. Unggah isi folder `source` pada cabang `main`. Pastikan `index.html` langsung berada di akar repositori, sejajar dengan `assets/`, `fonts/`, `editor.js`, `cleaner.js`, dan `inkora.css`. Pertahankan huruf besar dan kecil pada nama berkas.
3. Buka **Settings → Pages → Build and deployment**. Pilih **Deploy from a branch**, cabang **main**, folder **/(root)**, lalu **Save**.
4. Setelah proses publikasi selesai, gunakan alamat yang muncul di Pages. Untuk contoh repositori proyek di atas, alamatnya `https://username.github.io/inkora/`.

Jika kamu memilih versi HTML mandiri, cukup unggah satu berkas HTML dengan nama `index.html` di akar repositori. Pilih salah satu versi. Berkas ZIP memisahkan aset dan kode supaya mudah dimodifikasi.

Jangan sertakan halaman komik pribadi, berkas proyek, naskah, atau font berlisensi terbatas di repositori publik. Pilih semuanya dari dalam editor setelah situs terbuka.

Dokumentasi [GitHub Pages](https://docs.github.com/en/pages/getting-started-with-github-pages/configuring-a-publishing-source-for-your-github-pages-site).

## Memperbarui dari V1 hingga V4

Unduh proyek lama dalam format .inkora untuk cadangan. Unggah versi mandiri sebagai index.html atau perbarui semua berkas dari ZIP. Jangan mencampur skrip lama dengan skrip baru. Gunakan alamat situs yang sama supaya penyimpanan lokal tetap dapat diakses. Versi ini bisa membuka proyek V1 hingga V4. Simpan salinan proyek terpisah jika ingin mempertahankan versi lama.

## Warp dan Bersih di V5

- Pilih layer → **Properti → Warp · Pemenggalan**. Pilih Otomatis, Oval, Kotak, Berlian, Piramida, Terbalik, Jam pasir atau Manual. Coba **Jumlah baris** dari 1 hingga 16 atau Otomatis. Pola menjadi panduan lebar baris, hasilnya bergantung pada panjang kata, font, ruang balon dan jeda paksa. Jika jumlah baris tidak memungkinkan, lihat jumlah aktual di bawah pratinjau.
- **Edit baris** menyalin pemenggalan saat ini ke kolom teks. Pakai Enter untuk menentukan jeda. **Gabung baris** menyatukan baris dengan spasi dan kembali ke Otomatis. Efek distorsi V4 ada di **Efek lengkung huruf**.
- Sebelum menempel banyak dialog, pilih pola di **Naskah → Warp · Pemenggalan dialog baru** dan aktifkan **Sesuaikan ukuran teks**. Di naskah, gunakan dua karakter `\n` untuk jeda dalam satu dialog. Gaya balon dapat menyimpan pilihan pola dan jumlah baris.
- **Bersih → Smart Repair** memakai mask huruf otomatis saat kamu mengetuk balon. Buka Properti untuk memilih Otomatis, Pola, Garis, atau Gradasi. Bisa dibandingkan dengan kondisi awal. Layer teks terpisah dipertahankan. Mode ini berlaku untuk ketukan langsung di alat Bersih. Pembersihan saat Isi naskah dan Multi tetap menggunakan cara standar.
- Mask tergantung pendeteksian balon dan kontras tinta. Gambar rumit di dalam balon dapat ikut terpilih. Jika hasil kurang baik, gunakan Urungkan dan tandai sendiri lewat Pulihkan. Batas pemulihan per area sekitar 1,9 juta piksel termasuk tepi.
- Jalankan `node tests/flow-v5.cjs` dengan @napi-rs/canvas untuk memeriksa pemenggalan dan pemulihan enam balon latihan. Uji memeriksa perubahan di dalam mask serta kesamaan piksel di luar mask.

## Mengatur teks dan posisi

- **Multi → Ketuk** menampilkan garis seleksi mengikuti kontur balon yang berhasil ditelusuri. V4 memeriksa lebar bidang di kedua sisi lekukan sebelum memisahkannya. Titik tengah dihitung dari badan balon, dengan mengurangi pengaruh ekor panjang dan sudut runcing. Periksa hasil sebelum mengisi naskah.
- **Naskah → Sesuaikan ukuran teks** aktif secara bawaan. Saat dialog ditempel ke balon, ukuran dapat bertambah atau berkurang. Pemenggalan memperhitungkan ukuran huruf yang tampak, panjang kata, tinggi baris, garis luar, dan lebar balon pada berbagai ketinggian.
- Untuk mengatur layer lama, buka **Naskah → Rapikan balon satu halaman**. Hanya layer yang terlihat dan terkait dengan balon yang dihitung ulang. Ukuran dan posisi manual layer tersebut ikut diganti. Urungkan satu kali untuk mengembalikan semuanya. Untuk satu layer pilih **Properti → Pas & tengah**. Pilih **Properti → Posisi → Tengahkan tanpa ubah ukuran** untuk mempertahankan ukuran.
- Di **Properti → Warp · Pemenggalan → Efek lengkung huruf**, pilih Normal, Busur, Gelombang, Cembung, Bendera, Miring, Kipas, atau Cekung. Geser **Lengkungan** dari −100% sampai +100%. Efek tetap dapat diubah setelah proyek dibuka kembali. Jika layer terkait dengan balon, **Isi balon** mengatur luas ruang teks dari 55% sampai 94% dengan nilai awal 76%. **Susunan baris** menawarkan Otomatis, Oval, Kotak, dan Berlian. Batas balon yang terdeteksi tetap membatasi ruang tiap baris.
- Mengatur ukuran atau lebar teks secara manual menghentikan penyesuaian otomatis pada layer itu. Gunakan **Pas & tengah** untuk menghitung ulang. Periksa tepi setelah memutar teks, menambah bayangan, atau menggeser perspektif secara manual. Untuk naskah sangat panjang, pertimbangkan membagi dialog.
- JPG dan PNG hasil ekspor hanya berisi piksel. Gunakan proyek .inkora jika tersedia. Jika hanya ada gambar jadi, bersihkan tulisan dan tempel ulang terjemahannya. Untuk kontur terbuka atau tidak tepat, gunakan **Multi → Area** dan tandai ruang teks yang aman.

## Mencoba Multi

Tanda V5 terlihat di dekat logo, termasuk di HP. Untuk mencoba tanpa mengimpor gambar, buka menu judul proyek → **Latihan Multi V5**. Latihan menambahkan satu halaman. Pilih **Multi → Pindai** dan seret kotak mengelilingi seluruh contoh. Targetnya enam area dalam urutan baca. Pilih **Bersihkan** atau buka **Naskah** dan masukkan enam dialog berikut.

```text
Tiga malam kemudian...
Di observatorium.
Kau lihat itu?
Bintang jatuh!
Buatlah permohonan.
TERKIRIM
```

### Multi balon

- **Ketuk** untuk memilih satu bagian. Ketuk lagi untuk melepasnya. Pada kotak atau balon yang tersambung, ketuk tiap sisi secara terpisah.
- **Area** untuk membuat satu kotak per dialog. Pilih jenis, lalu seret mengelilingi teks saja. Ulangi sesuai kebutuhan. Saat pembersihan diaktifkan, seluruh isi kotak diganti berdasarkan piksel di tepinya. Jangan masukkan garis balon atau gambar yang perlu dipertahankan. Matikan **Bersihkan saat diisi** jika hanya ingin meletakkan teks.
- **Pindai** untuk memilih beberapa balon dalam sekali seret. Pilih arah baca (kiri ke kanan atau kanan ke kiri). Pusat balon harus berada di dalam kotak seleksi. Untuk halaman panjang, pindai per panel.
- Periksa nomor dan jenis balon di **Properti**. Gunakan panah naik untuk mengubah urutan dan tanda silang untuk melepas satu balon. Jenis di antrean menentukan gaya teks. Pembersihan mengikuti bentuk yang terdeteksi. Jika bentuknya salah, lepas pilihan dan tandai sendiri dengan **Area**.
- Di HP, lipat panel Properti untuk memperluas kanvas. Gunakan dua jari untuk menggeser atau memperbesar. Pilih **Buka naskah** untuk menempel terjemahan. Gunakan tombol **Isi naskah** setelah urutannya benar. Urungkan membatalkan satu batch sekaligus.

### Gaya balon

Pilih layer teks → **Properti → Gaya balon** di bawah Tipografi. Tentukan jenis, atur gaya teks, lalu pilih **Simpan gaya**. Jenis yang tersedia meliputi Dialog, Narasi kotak, Balon menyatu, Pikiran / sinar, Panel sistem, dan Efek suara. Efek suara dipilih secara manual. Nama yang sama memperbarui gaya lama untuk jenis tersebut. Tiap jenis bisa memuat hingga 60 gaya.

Pilih **Muat gaya** untuk layer aktif. Gaya terbaru menjadi gaya utama yang digunakan oleh penempatan otomatis. Pilih gaya lain dan tekan **Jadikan utama** untuk menggantinya. Sakelar **Pakai otomatis per jenis** mengendalikan penerapan otomatis. Ukuran bisa membesar atau mengecil saat penempatan otomatis aktif. Pilihan Warp dan susunan baris ikut disimpan. Posisi, perspektif, isi, dan visibilitas layer tetap independen.

Koleksi gaya tersimpan di browser untuk alamat web ini. Untuk memindahkannya atau mencadangkannya, pilih **Ekspor semua** lalu **Impor gaya** dengan berkas JSON. Berkas proyek .inkora menyimpan layer, tipografi yang sudah diterapkan, dan font proyek. Koleksi preset dicadangkan terpisah. Jika menggunakan font impor, masukkan font yang sama di proyek tujuan.

## Smart Repair

1. Mulai dari gambar asli. Jika gambar sudah telanjur buram, urungkan perubahan terlebih dahulu. Alat ini memperkirakan bagian yang tertutup dari contoh piksel lain.
2. Pilih **Pulihkan** dan gunakan **Otomatis** dahulu. Untuk titik raster atau garis tekstur rapat, bandingkan hasil dengan **Pola**. Gunakan **Garis** saat garis atau pola lurus terlihat di kedua sisi seleksi. Untuk bidang warna polos dan panel gradasi, gunakan **Gradasi**.
3. Saat menghapus efek suara besar, aktifkan **Gabungkan sapuan**, lalu tandai seluruh huruf beserta garis tepinya dengan kuas. Sisakan pola sehat di sekeliling huruf. Ketuk **Pulihkan** pada bilah di atas kanvas. Jika tumpukan sapuan dimatikan, alat bekerja setelah setiap sapuan.
4. Untuk huruf dengan bingkai putih yang tertutup, pilih **Kotak → Huruf bertepi putih** dan seret kotak rapat di sekeliling satu huruf. Hindari memasukkan bagian putih lain. Tingkatkan **Penutup celah** bila tepi terputus sedikit. Jika huruf bertumpuk, coba kuas manual dengan **Seluruh sapuan**. Ada juga mode tepi hitam.
5. Tekan dan tahan **Tahan untuk lihat awal** untuk membandingkan dengan kondisi sesaat sebelum pemulihan. Gunakan **Urungkan** jika hasilnya kurang baik. Untuk garis wajah atau bagian gambar yang unik, gunakan kloning manual.

## Warna dan perspektif

- Pilih satu layer teks. Ketuk **Perspektif** dan tarik keempat simpul di kanvas. Preset Kiri, Atas, dan Kanan bisa menjadi titik awal. **Reset** meluruskan kembali sudut. **Hapus perspektif** mengembalikan kendali ukuran dan rotasi biasa. Teks tetap dapat disunting.
- Di **Tampilan**, aktifkan **Gradasi teks**. Ketuk warna awal dan akhir, geser pengatur sudut, atau tukar arah kedua warna. Aktifkan **Garis luar** untuk mengatur tebal dan **Gradasi garis luar** secara terpisah.
- Ketuk bidang warna untuk membuka palet, pemilih rona, saturasi, kecerahan, HEX dan RGB. Warna terakhir tersedia selama sesi berlangsung. Pakai warna menyimpan perubahan. Batal mengembalikan warna semula.
- Ikon **Pipet** mengambil warna dari gambar dan layer teks yang terlihat. Geser untuk memeriksa piksel yang diperbesar, lalu lepaskan jari atau tombol mouse. Pipet tersedia untuk kuas, teks, bayangan, garis luar, dan tiap ujung gradasi. Tombol I mengambil warna untuk layer aktif atau kuas.

## Mencoba alur scanlation

1. Buka menu judul **Senja Terakhir** dan pilih **Tambah contoh mentah**. Halaman baru memuat tulisan Inggris yang sudah menyatu dengan gambar. Untuk mencoba materi sendiri, gunakan **Impor** atau seret gambar ke kanvas.
2. Untuk menghapus tulisan saja, pilih **Bersih** lalu klik bagian dalam balon. Area tertutup dan warna latar yang merata memberi hasil paling baik. Jika hasil tidak sesuai, segera urungkan. Toleransi dapat diatur di **Properti**.
3. Untuk memasang terjemahan, buka **Naskah**. Tempel dua baris ini.

   ```text
   Kau masih menungguku?
   Ya, aku sudah berjanji.
   ```

4. Pilih **Pilih beberapa balon** atau **Multi**. Klik balon atas lalu bawah. Nomor menunjukkan urutan baca. Klik ulang untuk membatalkan satu pilihan. Pilih **Isi naskah**. Pilihan **Bersihkan saat diisi** menghapus teks lama, termasuk layer teks yang titik tengahnya ada di balon. Matikan opsi tersebut jika ingin mempertahankan tulisan lama.
5. Untuk menempatkan satu per satu, pilih **Pasang berurutan**. Klik balonnya. Jika tidak ada balon tertutup yang terdeteksi, teks dipasang bebas. Tekan Esc atau **Selesai** untuk berhenti. Klik salah satu baris pada antrean untuk mulai dari sana.
6. Klik dua kali pada dialog untuk mengeditnya. Tarik kotak untuk memindahkan, titik sudut untuk mengubah ukuran dan lingkaran bawah untuk memutar. Gunakan **Pas & tengah** jika perlu. **Layer** mengatur urutan, duplikasi, dan visibilitas teks.
7. Pilih **Ekspor** untuk mengunduh halaman aktif dalam PNG, JPEG, WebP, PNG teks transparan, atau PNG latar tanpa layer teks. Gambar memakai resolusi asli. Garis seleksi, penanda, dan kontrol tidak ikut diekspor.

## Detail alat

- **Naskah** menerima TXT UTF-8 (satu baris nonkosong per dialog), TSV (kolom terakhir), dan SRT (satu blok per dialog). Gunakan `\n` untuk membuat baris baru dalam satu dialog. Masukkan terjemahan yang sudah tersedia. Aplikasi tidak melakukan OCR atau menerjemahkan bahasa secara otomatis.
- **Pulihkan** menggunakan kuas atau kotak. Untuk kotak, coba mode **Teks gelap** atau **Teks terang** agar bagian lain lebih terjaga. Atur kontras minimum dan perluasan seleksi. Mode **Seluruh sapuan** mengisi seluruh area yang ditandai.
- **Kuas** dapat mengecat dengan warna pilihan atau menyalin tekstur lewat **Kloning**. Pilih sumber, lalu usapkan pada tujuan. Alt + klik memilih sumber baru. Pada layar sentuh, gunakan tombol penentu sumber.
- **Teks** menambah layer di titik bebas atau di tengah balon tertutup. **Properti → Impor font** menerima TTF, OTF, WOFF dan WOFF2 hingga 30 MB per berkas. Gunakan font yang mendukung aksara bahasa tujuan. Inkora Comic merupakan font kapital Latin. Gunakan font impor untuk aksara lain.
- Tambahkan beberapa halaman lewat tombol **+** di bawah kanvas. Saat contoh pertama belum diubah, tombol **Impor** menggantikan contoh. Setelah proyek diubah, impor berikutnya menambahkan halaman. Gunakan menu judul untuk **Proyek baru**.
- Satu proyek terakhir dicadangkan di penyimpanan lokal browser jika tersedia. Tampilan **Tersimpan** berarti penyimpanan lokal selesai. Simpan juga berkas **.inkora** melalui menu judul atau Ekspor sebelum pindah perangkat, menghapus data browser, atau mengganti proyek. Berkas ini memuat gambar hasil pembersihan, layer teks, font impor dan naskah. Riwayat undo hanya tersedia selama sesi berjalan.

## Batas teknis

Pendeteksi menelusuri kontur luar dan pasangan lekukan untuk memisahkan dua bidang yang menyatu. Pola berkas sinar dan panel sistem biru-sian memakai pemeriksaan tersendiri. Bersih menghapus tinta gelap pada latar putih dan memperkirakan warna panel sistem dari sekeliling tulisan bertepi hitam. Balon terbuka, tiga atau lebih lobus, tulisan menyentuh garis luar, latar ramai dan panel berwarna lain mungkin perlu Area, Pulihkan atau kloning manual. Simpan gambar asli terpisah.

Smart Repair mengisi warna dengan interpolasi harmonik bertingkat. Mode Otomatis memeriksa detail di tepi lalu mencocokkan potongan tekstur bila perlu. Metode Garis mencari pergeseran yang berulang dalam sampel di luar seleksi, kemudian menghubungkan piksel yang cocok di kedua sisi. Alat ini memperkirakan detail yang hilang. Wajah, rambut, tulisan bertumpuk dan garis melengkung yang tertutup sepenuhnya masih dapat membutuhkan perbaikan manual.

Impor halaman dibatasi hingga 43 juta piksel dan 32.767 piksel per sisi. Batas efektif bisa lebih rendah, tergantung browser serta RAM. Potong strip panjang menjadi beberapa halaman jika dibutuhkan. Proses pemulihan dibatasi sekitar 1,9 juta piksel per seleksi termasuk tepi sampel. Bekerjalah per kata atau per baris untuk mengurangi beban.

## Pintasan

| Tombol | Fungsi |
| --- | --- |
| I | Pipet untuk teks atau kuas |
| V, B, R, K | Pilih, Bersih, Pulihkan, Kuas |
| T, M, H, Z | Teks, Multi, Geser, Zoom |
| Spasi + seret | Geser sementara |
| Ctrl + roda gulir | Perbesar atau perkecil di sekitar kursor |
| 0, P, Esc | Paskan halaman, pratinjau, keluar |
| Ctrl + Z, Ctrl + Y | Urungkan, ulangi |
| Ctrl + D, Delete | Duplikat, hapus layer |
| Ctrl + S, Ctrl + E | Simpan proyek, ekspor PNG |

## Pengembangan

Untuk menjalankan versi kode sumber di komputer, dari folder hasil ekstraksi jalankan `python3 -m http.server 8000`, lalu buka `http://localhost:8000/`. Untuk memeriksa algoritma pembersih jika Node.js tersedia, jalankan `node tests/cleaner.cjs` dari akar folder.

- `bubbles.js` menelusuri bentuk dan memisahkan balon. `multi.js` mengelola seleksi serta latihan. `styles.js` menyimpan, memuat, mengimpor dan mengekspor gaya.
- `editor.js` mengatur kanvas, alat, tipografi, berkas dan proyek.
- `cleaner.js` berisi algoritma pembersihan piksel. `repair-ui.js` mengatur seleksi, pemrosesan di Web Worker, dan perbandingan hasil.
- `typeset.js` mengukur huruf, menyeimbangkan baris dan menyesuaikan posisi.
- `effects.js` menangani Warp, perspektif empat titik dan gradasi warna.
- `colors.js` mengatur palet, pipet, serta pratinjau warna.
- `inkora.css` mengatur tata letak desktop dan seluler.
- `assets/` memuat ilustrasi contoh yang dibuat untuk editor, ikon, serta lisensi Lucide.
- `fonts/` memuat font lokal. Lisensi SIL Open Font License disertakan untuk masing-masing keluarga yang menggunakannya. Inkora Comic dibuat khusus untuk editor ini dan bebas digunakan, disematkan, diubah, atau dibagikan.


## Pengujian V4

Dari folder source, jalankan `node tests/typeset-v4.cjs` dengan pustaka uji @napi-rs/canvas. Uji membuat balon bersudut berekor panjang dan memeriksa jumlah area, titik tengah, ukuran huruf dari dua ukuran awal, pemenggalan kata, dan posisi piksel huruf. Delapan pilihan Warp diuji pada −80% dan +80% dengan dan tanpa perspektif. Pengujian memakai bentuk buatan agar bisa diulang tanpa materi pribadi.

Pada contoh tangkapan layar 674 × 1536, V3 membagi balon bersudut dan menempatkan penanda kiri sekitar (267, 659). V4 membaca satu badan balon dengan titik tengah sekitar (329, 657). Sampel kedua diuji pada sepuluh skala. Ini adalah koordinat layar uji. Hasil pada gambar asli dapat berbeda. Untuk pindai, batasi seleksi ke panel komik agar ikon aplikasi dan area putih di luar panel tidak ikut dipilih.

## Pengujian V3

Lima contoh JPEG pada ukuran sumber menghasilkan 2 kotak narasi, 2 dialog menyatu, 4 dialog dari dua pasang balon, 1 balon bersinar, dan 1 panel sistem. Pengujian membandingkan masing-masing area teks tetangga sebelum dan sesudah satu sisi dibersihkan. Pada contoh kotak, gambar sudah hampir kosong sehingga uji berfokus pada bentuk dan titik tengah. Hasil lima contoh ini belum mewakili seluruh jenis komik.

Dari folder sumber, jalankan `node tests/repair-v3.cjs` untuk menguji gradasi, garis miring dan pola titik dengan referensi piksel asli. Uji tambahan `node tests/multi-v3.cjs` memerlukan @napi-rs/canvas hanya ketika menjalankan pengujian. Halaman latihan diuji pada tiga skala.

Uji regresi tanpa dependensi tambahan tersedia melalui `node tests/cleaner.cjs` dan `node tests/effects.cjs`. Pengujian mencakup balon terbuka dan tertutup, huruf bertepi putih atau hitam, pola titik, perlindungan piksel di luar seleksi, serta geometri perspektif dan pemetaan balik.

Untuk uji pola, enam potongan dari satu tangkapan layar JPEG 674 × 1536 piksel diberi gangguan buatan berbentuk lingkaran, kotak, dan goresan. Ada 18 kasus dengan seleksi yang sudah diketahui, tanpa perluasan. Setiap hasil dibandingkan dengan piksel asli sebelum ditutupi pada area uji. Angka tiap baris berupa rerata dari 18 nilai per kasus. MAE adalah rata-rata selisih absolut nilai kanal warna pada skala 0–255. Nilai MAE lebih kecil dan PSNR lebih tinggi berarti lebih dekat ke piksel asli.

| Metode | MAE | PSNR |
| --- | ---: | ---: |
| Otomatis V2 | 8,52 | 27,48 dB |
| Gradasi V3 | 14,68 | 23,09 dB |
| Otomatis V3 | 8,37 | 27,70 dB |
| Pola V3 | 8,45 | 27,62 dB |

Uji ini tidak mengukur akurasi deteksi huruf, tidak menggunakan model ML sebagai pembanding, dan tidak menjamin hasil pada gambar lain. Gambar pengguna tidak disertakan. Untuk mengulang pengukuran, gunakan JPEG sumber yang sama dan pustaka jpeg-js pada lingkungan uji Node, kemudian jalankan `node tests/benchmark.cjs lokasi-gambar.jpg`. Pustaka itu hanya untuk menguji, aplikasi tetap berfungsi tanpa instalasi.
