# Byctech · Namaz Ekranı

Duvardaki tablette (Vale V10L, Android 13) kiosk olarak çalışacak namaz ekranı.

## v0.1
- Saat, miladi ve hicri tarih
- Günün vakitleri (İmsak, Güneş, Öğle, İkindi, Akşam, Yatsı), içinde bulunulan vakit vurgulu
- Sıradaki vakte geri sayım
- Vakitler Aladhan API'den (yöntem 13, Diyanet) aylık çekilir ve cihaza kaydedilir; internet giderse kayıtlı vakitler kullanılır
- Ekran açık kalır, tam ekran, yatay

## Tasarım (değiştirmeye açık)
- Renkler: `app/src/main/res/values/colors.xml`
- Yazı boyutları, boşluklar: `app/src/main/res/values/dimens.xml`
- Ekran yerleşimi: `app/src/main/res/layout/activity_main.xml`
- Vakit satırı: `app/src/main/res/layout/item_prayer_row.xml`
- Aktif vakit kutusu: `app/src/main/res/drawable/row_current_bg.xml`

## Ayarlar
`app/src/main/java/org/byctech/namaz/Config.kt`: şehir, koordinat, dakika düzeltmeleri.

## Derleme
Her `main` push'unda GitHub Actions APK derler ve Releases'e koyar.
İmza için repo secret'ları: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD` (yoksa debug anahtarıyla imzalanır).

## Plan
- v0.2 ezan · v0.3 slayt · v0.4 hatırlatma/takvim · v0.5 kalemle not · kiosk modu, gece karartma