# VOCD ve VOC2

Aynı depodan iki ayrı Android uygulaması çıkar. Her biri kendi şifresini, kendi sıkı modunu ve
kendi erişilebilirlik servisini kullanır; ikisi de kendini korur.

| | VOCD | VOC2 |
|---|---|---|
| İş | Tarayıcılarda site engeli, Özel DNS kartı, tanılama | connected2.me kilidi (Keşfet ve Shuffle) |
| Paket | `com.volkan.c2mblocker` (4.0 ile aynı) | `com.volkan.voc2` |
| Gradle modülü | `:vocd` | `:voc2` |
| Sürüm etiketi | `v5.0` | `voc2-v1.0` |
| APK | `VOCD-v5.0.apk` | `VOC2-v1.0.apk` |

Ortak parçalar (şifre, sıkı mod koruması, güncelleyici, olay günlüğü, tema, kurulum ve kilit
ekranları) `:core` kütüphanesindedir.

## Kurulum sırası (VOCD 4.0 kullanıyorsan)

C2 kilidi VOCD 5.0'dan çıktı ve VOC2'ye taşındı. Kilit arada boşa düşmesin diye:

1. **Önce VOC2'yi kur ve aç.** Yeni bir ana şifre üretir: kopyala ve güvenli bir yere kaydet.
   VOCD'nin şifresinden ayrıdır.
2. VOC2'de **Ayarlar → Kurulum → Erişilebilirlik servisi** → İndirilen uygulamalar → VOC2 → Aç.
3. connected2.me'yi aç; Keşfet ve Shuffle'ın üstünde ⛔ görmelisin.
4. **Sonra VOCD'yi 5.0'a güncelle** (eski sürümün üstüne kurulur). Şifre, site listesi ve
   ayarlar korunur; erişilebilirlik servisi açık kalır.

## Her uygulama için kurulum (Xiaomi / HyperOS dahil)

1. APK'yı kur, uygulamayı aç, ana şifreyi oluştur ve kaydet.
2. **Android 13+ / yeni MIUI:** Erişilebilirlik listesinde servis gri / "kısıtlı ayar" diyorsa:
   Ayarlar → Uygulamalar → (uygulama) → sağ üst ⋮ → **Kısıtlı ayarlara izin ver**.
3. Panelde **Ayarlar** sekmesi → Kurulum:
   - **Erişilebilirlik servisi** → İndirilen uygulamalar → uygulama → Aç.
   - **Pil kısıtlaması** → Kaldır (Xiaomi'de "Kısıtlama yok").
   - **Otomatik başlatma** → uygulamayı aç.
   - **Cihaz yöneticisi** → Etkinleştir. Etkinken uygulama, yönetici yetkisi kaldırılmadan ne
     ana ekrandan ne ayarlardan silinebilir. Uygulama bu yetkiyle başka hiçbir şey yapmaz.
     Android 13+ / HyperOS "kısıtlı ayar" derse yine ⋮ → **Kısıtlı ayarlara izin ver**.
4. Xiaomi'de son uygulamalar ekranında uygulamayı aşağı çekip **kilitle** (asma kilit).

Kurulum adımlarını VOCD ve VOC2 için ayrı ayrı yap: her uygulamanın kendi servisi ve kendi
cihaz yöneticisi var.

## VOC2: hedef uygulama

Varsayılan hedef `com.connected2.ozzy.c2m` ve adında `connected2` geçen her paket. Kilit
çıkmazsa: connected2.me'yi aç, VOC2'ye dön → C2 Kilidi sekmesi → "Son görülen uygulamalar"
listesinden C2'nin paketini **Ekle** → Kaydet. Ana ekran, klavye ve ayarlar bu listeye girmez.

Sekme sırası `C2LockService.java` içinde: `BLOCKED_TABS = {0, 2}` (0 = en sol), `SAFE_TAB = 1`.

## Sıkı mod

Açıkken yalnızca dört ekran korunur, her biri uygulamanın kendisine ait olanı:

1. uygulama bilgisi sayfası (durmaya zorla, kaldır, verileri temizle),
2. erişilebilirlik servisinin ayrıntı sayfası (liste sayfası serbest),
3. cihaz yöneticisini kaldırma ekranı,
4. kurulum aracının kaldırma iletişim kutusu.

Bu ekranlardan biri açılınca ekran bir karede kaplanır (dokunuşlar alttaki düğmelere ulaşmaz),
ardından geri ve ana ekran tuşuna basılır. Diğer ayar sayfaları, pil ve bildirim ayarları,
ana ekran ve son uygulamalar hiç taranmaz. Ekranlar sınıf adı, düğme kimlikleri ve
uygulamanın kendi adı / açıklamasıyla tanınır; telefonun dili değişse de çalışır.

Şifreyi girmek korumayı kapatmaz. Uygulamanın açtığı ayar ekranları da (pil, otomatik
başlatma, bağlantılar) serbest süre açmaz. Yalnızca Ayarlar → Sıkı mod → **10 dk kapat**
korumayı kısa süre kapatır ("Şimdi kilitle" ile erken bitirilebilir). Güncelleme kurulurken
yalnızca kurulum aracının kendi güncelleme iletişim kutusu serbesttir.

### Uygulamayı bilerek kaldırmak

1. Uygulamada Ayarlar → Sıkı mod → **10 dk kapat**.
2. Telefonun Ayarlar → Şifreler ve güvenlik (Xiaomi: Gizlilik) → **Cihaz yöneticisi
   uygulamaları** → uygulama → Devre dışı bırak.
3. Uygulamayı normal şekilde kaldır.

Faz 3'te bu akış uygulamanın içine taşınacak ve gecikmeye bağlanacak.

Gelecek fazlar (henüz yok):
- **Faz 3 — Gecikmeli gevşetme:** engeli / sıkı modu kapatmak, site silmek ve geçici
  korumasızlık 24 saat sonra yürürlüğe girecek. Sıkılaştırmalar anında.
- **Faz 5 — "Engeli test et":** engelin çalıştığını görmek için gerçek bir site açmaya gerek
  kalmayacak.
- **Faz 6 — ADB ile güçlendirme:** servisler kapatılınca kendini geri açacak.

## Şifreyi kaybedersen

Telefonu **Güvenli mod**da başlat (üçüncü parti erişilebilirlik servisleri çalışmaz),
önce cihaz yöneticisini kapat (Ayarlar → Cihaz yöneticisi uygulamaları), sonra uygulamayı normal
şekilde kaldır. Bu kaçış yolu bilerek bırakıldı.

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
- Sürüm adında `-` varsa (ör. `5.0-faz1`) GitHub'da ön sürüm olur; telefondaki güncelleyici ön
  sürümleri ve taslakları atlar.
- VOC2 sürümleri GitHub'da "latest" işaretlenmez: VOCD 4.0'ın güncelleyicisi "latest"e bakıyor.
- Uygulama içindeki **Güncelleme** kartı yalnızca kendi önekine (`v` / `voc2-v`) ve kendi APK
  adına bakar; indirilen APK'nın paketi, imzası ve `versionCode`'u doğrulanır.
