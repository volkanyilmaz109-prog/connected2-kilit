# VOCD ve VOC2

Aynı depodan iki ayrı Android uygulaması çıkar. Her biri kendi şifresini, kendi sıkı modunu,
kendi erişilebilirlik servisini ve kendi cihaz yöneticisini kullanır; ikisi de kendini korur.

| | VOCD | VOC2 |
|---|---|---|
| İş | Tarayıcılarda site engeli, uygulama engeli, Özel DNS | connected2.me ekran kilidi |
| Paket | `com.volkan.c2mblocker` (4.0 ile aynı) | `com.volkan.voc2` |
| Gradle modülü | `:vocd` | `:voc2` |
| Sürüm etiketi | `v5.0` | `voc2-v1.0` |
| APK | `VOCD-v5.0.apk` | `VOC2-v1.0.apk` |

Ortak parçalar (şifre, sıkı mod koruması, gecikmeli gevşetme, güncelleyici, olay günlüğü,
ADB onarımı, tema, kurulum ve kilit ekranları) `:core` kütüphanesindedir.

## Kurulum sırası (VOCD 4.0 kullanıyorsan)

C2 kilidi VOCD 5.0'dan çıktı ve VOC2'ye taşındı. Kilit arada boşa düşmesin diye:

1. **Önce VOC2'yi kur ve aç.** Yeni bir ana şifre üretir: kopyala ve güvenli bir yere kaydet.
   VOCD'nin şifresinden ayrıdır. Bekleme süresini seç (önerilen 24 saat).
2. VOC2'de aşağıdaki kurulum adımlarını yap.
3. connected2.me'yi aç; Keşfet, Shuffle ve Promote'a girince ekran örtülmeli ve Sohbet'e dönmeli.
4. **Sonra VOCD'yi 5.0'a güncelle** (eski sürümün üstüne kurulur). Şifre, site listesi ve
   ayarlar korunur; erişilebilirlik servisi açık kalır. Bekleme süresi 24 saat olur.
5. VOCD'de de kurulum adımlarını yap.

## Her uygulama için kurulum (Xiaomi / HyperOS dahil)

Panelde **Ayarlar** sekmesi → Kurulum:

1. **Erişilebilirlik servisi** → İndirilen uygulamalar → uygulama → Aç.
   Android 13+ / yeni MIUI gri / "kısıtlı ayar" derse: Ayarlar → Uygulamalar → uygulama →
   sağ üst ⋮ → **Kısıtlı ayarlara izin ver**, sonra tekrar dene.
2. **Pil kısıtlaması** → Kaldır (Xiaomi'de "Kısıtlama yok").
3. **Otomatik başlatma** → uygulamayı aç.
4. **Cihaz yöneticisi** → Etkinleştir. Etkinken uygulama, yönetici yetkisi kaldırılmadan ne
   ana ekrandan ne ayarlardan silinebilir. Uygulama bu yetkiyle başka hiçbir şey yapmaz.
5. Xiaomi'de son uygulamalar ekranında uygulamayı aşağı çekip **kilitle** (asma kilit).

## Sıkı mod

Açıkken yalnızca dört ekran korunur, her biri uygulamanın kendisine ait olanı:

1. uygulama bilgisi sayfası (durmaya zorla, kaldır, verileri temizle),
2. erişilebilirlik servisinin ayrıntı sayfası (liste sayfası serbest),
3. cihaz yöneticisini kaldırma ekranı,
4. kurulum aracının kaldırma iletişim kutusu.

Bu ekranlardan biri açılınca ekran bir karede kaplanır (dokunuşlar alttaki düğmelere ulaşmaz),
ardından geri ve ana ekran tuşuna basılır. Diğer ayar sayfaları, ana ekran ve son uygulamalar
hiç taranmaz. Ekranlar sınıf adı, düğme kimlikleri ve uygulamanın kendi adı / açıklamasıyla
tanınır; telefonun dili değişse de çalışır. Şifreyi girmek korumayı kapatmaz.

## Gecikmeli gevşetme (taahhüt kilidi)

Korumayı gevşeten her değişiklik **bekleme süresinden sonra** yürürlüğe girer; sıkılaştırmalar
anında. Bekleme süresi kurulumda seçilir (6 / 24 / 72 saat; önerilen 24). Uzatmak anında,
kısaltmak şimdiki süre kadar bekler.

Gecikmeli olanlar: sıkı modu kapatmak, korumayı geçici kapatmak (10 dk), uygulamayı kaldırmak,
servis onarımını kapatmak; VOCD'de tarayıcı engelini kapatmak, site / anahtar kelime silmek,
listeyi temizlemek, uygulama engelini kaldırmak, Özel DNS zorlamasını kapatmak; VOC2'de kapalı
bir ekranı açmak, hedef listesinden paket çıkarmak.

- Bekleyenler **Ayarlar → Bekleyen istekler**'de görünür; istediğin an **İptal et**.
- Süre dolunca bildirim gelmez; paneli açınca uygulanır. "Korumayı geçici kapat" ve
  "Uygulamayı kaldır" süre dolunca **Uygula**'ya basınca başlar.
- Süre cihaz saatinden bağımsız ölçülür: saati ileri almak işe yaramaz; yeniden başlatmada
  biriken süre korunur, saat geri alınıp yeniden başlatılırsa süre baştan başlar. Telefonun
  kapalı kaldığı süre sayılmaz. Yanlış şifre beklemesi de aynı sayaçla ölçülür.

### Uygulamayı bilerek kaldırmak

Ayarlar → Taahhüt → **Uygulamayı kaldır** → istek oluştur. Süre dolunca Bekleyen istekler'de
**Uygula**: uygulama kendi cihaz yöneticiliğini kaldırır, kaldırma ekranını açar ve o ekran
için 10 dk korumasız süre açılır. ADB onarımında "diğer uygulamanın servisini de aç" açıksa
önce o uygulamada bu ayarı kapat.

## VOCD

- **Tarayıcılarda engelle:** listedeki siteler tüm tarayıcılarda açılmaz, VPN açıkken de.
  Noktasız girişler anahtar kelimedir: alan adında, adresin yolunda ve sorgusunda (bir sözcüğün
  başında) ve arama motoru sayfalarında (Google, Bing, Yandex, DuckDuckGo, Yahoo) sorgu ve sonuç
  metinlerinde aranır. Google uygulaması da denetlenir. En kısa anahtar kelime 4 harf.
- **Önerilen anahtar kelimeler:** Engelli siteler → Toplu yükle → Önerilen anahtar kelimeler
  (onaylarsan eklenir).
- **Engeli test et:** her zaman engelli zararsız bir test adresi (`vocd-test.example.org`)
  açılır ve engel ekranı çıkar. Engelin çalıştığını görmek için **gerçek bir site açmana hiç
  gerek yok.**
- **Uygulama engelle:** listedeki uygulama açılınca ekranın tamamı kaplanır (X, Reddit,
  Telegram gibi içerik uygulamaları için). Başlangıçta boş.
- Engel ekranı alan adını göstermez. Sayaçlar varsayılan gizli (Siteler → Sayaçları göster).

## VOC2: izinli ekranlar

C2 öndeyken her ekran kurallara göre sınıflanır (`voc2/src/main/assets/c2_rules.json`).
İzinli olmayan ekran görünür olduğu sürece C2'nin tamamı opak bir örtüyle kaplanır ve
Sohbet'e dönülür; kapalı bir sekmeye dokunulduğu an örtü önleyici olarak açılır. Örtü konum
kovalamadığı için klavye ve gezinme çubuğuyla titremez.

- Açık: sohbet listesi, kendi profilin. Kapalı: Keşfet, Shuffle, Promote.
- C2 Kilidi sekmesi → **Ekranlar**: bir ekranı açmak gecikmeli, kapatmak anında.
- **Henüz tamamlanmadı:** sohbet ekranı, hikâye görüntüleyici, başkasının profili ve etiket
  ekranlarının imzaları telefondan kaydedilmeli. Kural dosyası "doğrulanmadı" iken tanınmayan
  ekranlar açık kalır ve olay günlüğüne yazılır. Ayarlar → Tanılama → **C2 ekran kaydedici** ile
  bu ekranları kaydedip paylaş; imzalar eklenince dosyada `"verified": true` yapılır ve tanınmayan
  ekranlar kapanır.
- Hedef uygulama: varsayılan `com.connected2.ozzy.c2m`. Kilit çıkmazsa C2'yi aç, VOC2'ye dön →
  "Son görülen uygulamalar"dan C2'yi **Ekle** → Kaydet. Ana ekran, klavye ve ayarlar listeye girmez.

## Güçlendirme (ADB, isteğe bağlı)

Bilgisayarda USB hata ayıklama açıkken bir kez:

```
adb shell pm grant com.volkan.c2mblocker android.permission.WRITE_SECURE_SETTINGS
adb shell pm grant com.volkan.voc2 android.permission.WRITE_SECURE_SETTINGS
```

`adb`: `C:\Users\AlsimVLK\android-build-tools\sdk\platform-tools\adb.exe`.

Sonra her uygulamada Ayarlar → **Güçlendirme (ADB)**:

- **Servisini kendiliğinden aç** (varsayılan açık): erişilebilirlik servisi kapatılırsa geri
  açılır. Listeye yalnızca eklenir, başka servisler silinmez.
- **Diğer uygulamanın servisini de aç:** VOCD ve VOC2 birbirini onarır (durmaya zorlanan
  uygulama kendini onaramaz). Şifreler ve paneller ayrı kalır.
- **Geliştirici seçeneklerini kapalı tut** (isteğe bağlı): USB hata ayıklamayı da kapatır, ADB ile
  geri almayı zorlaştırır. ADB adımlarını bunu açmadan önce bitir.
- VOCD → Siteler → **Özel DNS'i zorla:** Özel DNS seçilen filtreye (önerilen CleanBrowsing
  Yetişkin) yazılır, değiştirilirse geri yazılır. Kapatınca önceki ayar geri yüklenir.
  **VPN açıkken Özel DNS atlanabilir**; tarayıcı engeli VPN'den bağımsız çalışır.

Onarımlar ayar değişince, açılışta ve 15 dakikada bir çalışır; geçici korumasızlık sırasında
çalışmaz. Kapatmak bekleme süresinden sonra yürürlüğe girer.

## Şifreyi kaybedersen / son kaçış yolu

Telefonu **Güvenli mod**da başlat (üçüncü parti erişilebilirlik servisleri çalışmaz). Ayarlar →
Cihaz yöneticisi uygulamaları → uygulamayı devre dışı bırak, sonra normal şekilde kaldır.
Bu kaçış yolu bilerek bırakıldı; telefon kurtarılamaz duruma girmesin. (Device Owner ile bunu da
kapatmak ayrı ve riskli bir adımdır; yapılmadı.)

## Derleme

```bash
export JAVA_HOME=/c/Users/AlsimVLK/android-build-tools/jdk17
./gradlew testDebugUnitTest assembleDebug
```

APK'lar: `vocd/build/outputs/apk/debug/vocd-debug.apk`, `voc2/build/outputs/apk/debug/voc2-debug.apk`.
İkisi de `keystore/c2m.keystore` ile imzalanır (parolalar `keystore.properties` içinde, git dışında).
**Anahtar dosyasını kaybetme**: aynı anahtarla imzalanmayan APK eski sürümün üstüne kurulmaz.

## Güncelleme ve yayın

- Her teslimde ilgili modülün `versionCode`'unu bir artır (`vocd/build.gradle`, `voc2/build.gradle`).
- Etiket `versionName` ile aynı olmalı: VOCD için `v<versionName>`, VOC2 için `voc2-v<versionName>`.
  Etiket gönderilince GitHub Actions APK'yı derleyip sürüm olarak yayınlar.
- Sürüm adında `-` varsa (ör. `5.0-rc1`) GitHub'da ön sürüm olur; telefondaki güncelleyici ön
  sürümleri ve taslakları atlar.
- VOC2 sürümleri GitHub'da "latest" işaretlenmez: VOCD 4.0'ın güncelleyicisi "latest"e bakıyor.
- Uygulama içindeki **Güncelleme** kartı yalnızca kendi önekine (`v` / `voc2-v`) ve kendi APK
  adına bakar; indirilen APK'nın paketi, imzası ve `versionCode`'u doğrulanır. Kurulum sırasında
  sıkı mod serbest bırakılmaz; yalnızca kurulum aracının kendi güncelleme kutusu bekletilir.
