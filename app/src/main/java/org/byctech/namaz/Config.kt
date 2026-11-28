package org.byctech.namaz

/** Bütün ayarlar burada. Değiştirince push et, yeni APK derlenir. */
object Config {
    const val CITY_NAME = "Bochum"
    const val LATITUDE = 51.4818
    const val LONGITUDE = 7.2162
    const val TIMEZONE = "Europe/Berlin"

    /** Aladhan hesaplama yöntemi. 13 = Diyanet İşleri Başkanlığı */
    const val METHOD = 13

    /**
     * Dakika düzeltmesi, sırasıyla: İmsak, Güneş, Öğle, İkindi, Akşam, Yatsı.
     * Diyanet takvimiyle 1-2 dk fark olursa buradan düzelt. Örnek: Öğle 1 dk geç -> 1
     */
    val OFFSETS = intArrayOf(0, 0, 0, 0, 0, 0)
}

object Names {
    val PRAYERS = listOf("İmsak", "Güneş", "Öğle", "İkindi", "Akşam", "Yatsı")

    val HIJRI_MONTHS = listOf(
        "Muharrem", "Safer", "Rebiülevvel", "Rebiülahir",
        "Cemaziyelevvel", "Cemaziyelahir", "Recep", "Şaban",
        "Ramazan", "Şevval", "Zilkade", "Zilhicce"
    )
}
