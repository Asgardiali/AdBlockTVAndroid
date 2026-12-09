# Reklamsız Tube (Android TV)

YouTube TV arayüzünü (youtube.com/tv) tam ekran açan ve reklamları 3 katmanda engelleyen küçük bir Android TV uygulaması.
Wisdom Share vb. Çin yapımı Android TV'lerde (Android 5.0+) USB ile kurulmak üzere tasarlandı. Harici kütüphane kullanmaz.

## 1) APK'yı üretmek (bilgisayarda Android Studio KURMADAN)

1. https://github.com adresinde ücretsiz hesap açın, **New repository** ile yeni (Private olabilir) bir depo oluşturun.
2. Bu klasörün İÇİNDEKİ her şeyi depoya yükleyin (**Add file > Upload files**; klasörleri sürükleyip bırakın).
   - `.github` klasörü yüklenmezse: **Add file > Create new file**, dosya adına `.github/workflows/build.yml` yazın ve
     bu projedeki `build.yml` içeriğini yapıştırıp kaydedin.
3. Depoda **Actions** sekmesi > **APK derle** > **Run workflow**. 2-4 dakika sonra bitince çalışmanın içindeki
   **ReklamsizTV-apk** çıktısını indirin; zip'in içinden `app-debug.apk` çıkar.

(Android Studio'su olanlar projeyi doğrudan açıp Build > Build APK ile de üretebilir.)

## 2) TV'ye USB ile kurmak

1. `app-debug.apk` dosyasını USB belleğe (FAT32) kopyalayın.
2. TV'de Ayarlar > Güvenlik'ten "Bilinmeyen kaynaklar" iznini açın (bazı TV'lerde dosya yöneticisi için izin istenir).
3. USB'yi TV'ye takın, bir dosya yöneticisiyle APK'ya tıklayıp yükleyin. TV'nin kendi yöneticisi yüklemeyi
   engellerse X-plore veya FX File Explorer gibi bir yönetici kullanın.
4. Uygulama listesinden **Reklamsız Tube**'u açın. Google hesabınızla giriş TV kodu ile yapılır (isteğe bağlı).

## Kumanda tuşları

| Tuş | İşlev |
|---|---|
| Yön tuşları / TAMAM | Gezinme |
| GERİ | Bir önceki ekran |
| GERİ'ye 1,5 sn basılı tut | Uygulamadan çık |
| MENÜ veya KIRMIZI | Tarayıcı kimliğini değiştir (sayfa açılmıyor/bozuk görünüyorsa deneyin) |
| YEŞİL | Sayfayı yenile |

## Sorun olursa (güncelleme için bana neyi yazmalı?)

- Uygulama açılıyor mu? Siyah ekran / hata sayfası / YouTube arayüzü mü geliyor?
- Reklam hâlâ çıkıyor mu? Videonun başında mı, ortasında mı, ana sayfada mı?
- Hata sayfasında yazan "Chrome sürümü" numarası.
- Adb kullanabiliyorsanız: `adb logcat -s RekTV` çıktısı (hangi isteklerin engellendiği ve betiğin
  yüklenip yüklenmediği orada yazar).

Güncelleme genelde tek dosya: engel listesi `AdFilter.java`, reklam temizleme kuralları `assets/adblock.js`.

## Bilinen sınırlar

- YouTube reklamı doğrudan video akışının içine gömerse (sunucu tarafı reklam ekleme) bu yöntem onu silemez; yedek katman
  yalnızca atlama/sona sarma dener.
- Eski TV'lerde "Android System WebView" çok eskiyse YouTube TV arayüzü hiç açılmayabilir; bu durumda WebView'i güncellemek gerekir.
- Bu proje YouTube ile bağlantılı değildir; YouTube arayüzünü değiştirdiğinde güncelleme gerekebilir.
