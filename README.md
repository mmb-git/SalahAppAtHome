# Byctech · Namaz Ekranı

Byctech tarafından geliştirilmiştir.

Duvardaki tablette (Vale V10L, Android 13) kiosk olarak çalışacak namaz ekranı.

## Özellikler (v0.5)
- Saat, miladi ve hicri tarih, sıradaki vakte geri sayım
- Günün vakitleri; içinde bulunulan vakit vurgulu
- Vakitler Aladhan API'den (yöntem 13, Diyanet) aylık çekilir, cihaza kaydedilir; internet giderse kayıtlı vakitler kullanılır
- **Uygulama içi ayarlar:** ana ekrana 2 saniye basılı tut → tasarım editörü, şehir arama, hesaplama yöntemi, dakika düzeltmeleri
- **Telefon desteği:** tablette yatay, telefonda dikey yerleşim (ikisi de tema.json içinde)
- **Ezan:** Ayarlar → 🔔 Ezan ekranında her vakit için AÇIK/KAPALI; "🎵 Sesi değiştir" ile kendi ezan sesini seç. Ekrana ya da bildirimdeki Durdur'a dokununca durur. Ses: `app/src/main/res/raw/ezan.ogg` (Wikimedia Commons, "Beautiful adhan", CC0)
- **Slayt:** namaz ekranı ile resimler ve ayetler sırayla gelir; vakte yakınken namaz ekranı sabit kalır. Ayarlar → Slayt
- **Ayet sayfası:** Arapça + Türkçe meal; uygulama önersin (assets/ayetler.json, 40 ayet) ya da sure/ayet seçerek kendin belirle. Tasarımı ve arka planı editörde "📖 Ayet sayfası"
- Kur'an verisi: Arapça Tanzil (quran-simple), meal Diyanet İşleri; alquran.cloud üzerinden alındı (assets/quran.js)
- **Google Takvim:** "iCal biçiminde gizli adres" ile; editörde "Aylık takvim" ve "Yaklaşan etkinlikler" öğeleri, dokununca tam ekran takvim
- **Kalemle not:** Ayarlar → ✏️ Not; editörde "Not" öğesi ile namaz ekranında görünür
- **Gece karartma:** yatsıdan sonra imsaka kadar; dokununca 1 dk aydınlanır
- **Kiosk:** ana ekran uygulaması olarak seçilebilir + isteğe bağlı ekran sabitleme
- **Yedek:** her şeyi tek dosyaya dışa/içe aktarma
- **Harita sayfası:** gidilen ülkeler dünya haritasında, üstlerinde yanıp sönen kırmızı nokta (Natural Earth, public domain)
- **Serbest sayfa:** istediğin gibi tasarlanan boş sayfa
- Yazı tipi: Amiri (SIL Open Font License) — Arapça ayetler için
- Uygulama logosu (hilal, yıldız, kubbe)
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
tablette gerçek test, ince ayarlar
