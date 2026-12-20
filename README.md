# Yalın

<img src="docs/simge.png" width="128" alt="Yalın simgesi">

Reklam ve izleyici engelleyen, yalın ve hafif bir Android tarayıcısı (Kotlin + Android WebView).

## Kullan

**Web sürümü (kurulum gerektirmez):** https://semicalm.github.io/Taray-c-m/

Telefonda açın, Chrome menüsünden **Ana ekrana ekle**'ye dokunun. Sayfa, Android'in
**Özel DNS** ayarıyla tüm telefonda reklamları engellemeyi adım adım kurdurur ve
korumanın açık olup olmadığını denetler.

**Android uygulaması (APK):** [Sürümler → son-surum](../../releases/tag/son-surum) → `Yalin.apk`

## Özellikler (Android uygulaması)

- **Reklam engelleme**: Sayfadaki her istek kontrol edilir, engel listesindeki alan
  adlarına (ve alt alan adlarına) giden istekler boş yanıtla kesilir.
  Gömülü liste: [StevenBlack/hosts](https://github.com/StevenBlack/hosts) (~92 bin alan adı).
- **Görsel temizlik**: Engellemeden kaçan yaygın reklam kutuları CSS ile gizlenir.
- **Kalkan sayacı**: Sayfada kaç istek engellendiğini gösterir. Dokununca site bazında engellemeyi aç/kapat.
- **Filtre güncelleme**: Menüden listeyi internetten günceller; hosts, AdBlock `||alanadi^`
  ya da düz alan adı listesi adresi verilebilir.
- Sekmeler, masaüstü sitesi modu, arama motoru seçimi (DuckDuckGo, Google, Bing, Yandex, Startpage)
- Açılır pencere engelleme, üçüncü taraf çerezleri kapalı
- İndirmeler, dosya yükleme, tam ekran video, aşağı çekerek yenileme
- Varsayılan tarayıcı olarak seçilebilir
- Açık/koyu tema

## Sınırlar

WebView tabanlı engelleme alan adına göre çalışır. YouTube gibi reklamı videonun kendi
sunucusundan veren sitelerde video içi reklamlar engellenemez.

## Derleme

```bash
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest
```

JDK 17+ ve Android SDK (compileSdk 35) gerekir.

## İmza anahtarı

`app/debug.keystore` depoda tutulan bir imza anahtarıdır (şifre: `android`). Böylece
her CI derlemesi aynı imzayla çıkar ve yeni sürüm eskisinin üzerine kurulabilir.
Play Store'a yüklemek için kendi gizli anahtarınızı kullanın.
