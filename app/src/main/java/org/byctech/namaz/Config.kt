package org.byctech.namaz

/** Varsayılan ayarlar. Uygulamadaki Ayarlar ekranından değiştirilebilir. */
object Config {
    const val CITY_NAME = "Bochum"
    const val LATITUDE = 51.4818
    const val LONGITUDE = 7.2162

    /** Aladhan hesaplama yöntemi. 13 = Diyanet İşleri Başkanlığı */
    const val METHOD = 13

    /** Dakika düzeltmesi: İmsak, Güneş, Öğle, İkindi, Akşam, Yatsı */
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
