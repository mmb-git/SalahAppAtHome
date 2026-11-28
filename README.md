# Byctech · Namaz Ekranı

Duvardaki tablette (Vale V10L, Android 13) kiosk olarak çalışacak namaz ekranı.

## Özellikler (v0.2)
- Saat, miladi ve hicri tarih, sıradaki vakte geri sayım
- Günün vakitleri; içinde bulunulan vakit vurgulu
- Vakitler Aladhan API'den (yöntem 13, Diyanet) aylık çekilir, cihaza kaydedilir; internet giderse kayıtlı vakitler kullanılır
- **Tasarım tamamen `tema.json` ile**: öğelerin yeri/boyutu, renkler, yazı tipleri, ikonlar, arka plan resmi, motif

## Tasarım nasıl değiştirilir
1. `tools/tasarim-editoru.html` dosyasını indirip tarayıcıda aç
2. Öğeleri sürükle, ikon/resim ekle, renkleri seç
3. **📦 tema.json indir**
4. GitHub'da `app/src/main/assets/tema.json` dosyasının üstüne yükle → yeni APK otomatik derlenir

## Ayarlar
`app/src/main/java/org/byctech/namaz/Config.kt`: şehir, koordinat, dakika düzeltmeleri.

## Derleme
Her `main` push'unda GitHub Actions APK derler ve Releases'e koyar.
İmza için repo secret'ları: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`.

## Plan
v0.3 ezan · v0.4 slayt · v0.5 hatırlatma/takvim · v0.6 kalemle not · kiosk modu, gece karartma
