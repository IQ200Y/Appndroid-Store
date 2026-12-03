package com.ios27.appstore.data.settings

import java.util.Locale

/**
 * Complete ISO 4217 world currency catalog with English & Arabic country search metadata,
 * accurate decimal precision (`fractionDigits`), and baked-in USD fallback rates so
 * currency conversion works cleanly even offline before live FX rates load.
 */
object CurrencyCatalog {

    val POPULAR_CODES: List<String> = listOf(
        "IQD", "SAR", "KWD", "JOD", "AED", "EGP", "EUR", "GBP", "TRY", "USD"
    )

    private data class CurrencyEntry(
        val info: CurrencyInfo,
        val usdRate: Double
    )

    private val ENTRIES: List<CurrencyEntry> = listOf(
        entry("AED", "UAE Dirham", "AED", "United Arab Emirates", listOf("United Arab Emirates", "UAE", "Dubai", "Abu Dhabi", "الإمارات", "الامارات", "دبي", "أبوظبي"), 2, 3.6725),
        entry("AFN", "Afghan Afghani", "AFN", "Afghanistan", listOf("Afghanistan", "أفغانستان"), 2, 68.5),
        entry("ALL", "Albanian Lek", "ALL", "Albania", listOf("Albania", "ألبانيا"), 2, 92.5),
        entry("AMD", "Armenian Dram", "AMD", "Armenia", listOf("Armenia", "أرمينيا"), 2, 387.5),
        entry("ANG", "Netherlands Antillean Guilder", "ANG", "Curaçao", listOf("Curaçao", "Curacao", "Sint Maarten", "كوراساو"), 2, 1.79),
        entry("AOA", "Angolan Kwanza", "AOA", "Angola", listOf("Angola", "أنغولا"), 2, 912.0),
        entry("ARS", "Argentine Peso", "AR$", "Argentina", listOf("Argentina", "الأرجنتين"), 2, 998.0),
        entry("AUD", "Australian Dollar", "A$", "Australia", listOf("Australia", "أستراليا"), 2, 1.53),
        entry("AWG", "Aruban Florin", "AWG", "Aruba", listOf("Aruba", "أروبا"), 2, 1.79),
        entry("AZN", "Azerbaijani Manat", "AZN", "Azerbaijan", listOf("Azerbaijan", "أذربيجان"), 2, 1.70),
        entry("BAM", "Bosnia-Herzegovina Convertible Mark", "BAM", "Bosnia and Herzegovina", listOf("Bosnia and Herzegovina", "Bosnia", "البوسنة والهرسك"), 2, 1.80),
        entry("BBD", "Barbadian Dollar", "BBD", "Barbados", listOf("Barbados", "باربادوس"), 2, 2.0),
        entry("BDT", "Bangladeshi Taka", "৳", "Bangladesh", listOf("Bangladesh", "بنغلاديش"), 2, 119.5),
        entry("BGN", "Bulgarian Lev", "BGN", "Bulgaria", listOf("Bulgaria", "بلغاريا"), 2, 1.80),
        entry("BHD", "Bahraini Dinar", "BHD", "Bahrain", listOf("Bahrain", "البحرين"), 3, 0.376),
        entry("BIF", "Burundian Franc", "BIF", "Burundi", listOf("Burundi", "بوروندي"), 0, 2890.0),
        entry("BMD", "Bermudian Dollar", "BMD", "Bermuda", listOf("Bermuda", "برمودا"), 2, 1.0),
        entry("BND", "Brunei Dollar", "BND", "Brunei", listOf("Brunei", "بروناي"), 2, 1.34),
        entry("BOB", "Bolivian Boliviano", "BOB", "Bolivia", listOf("Bolivia", "بوليفيا"), 2, 6.91),
        entry("BRL", "Brazilian Real", "R$", "Brazil", listOf("Brazil", "البرازيل"), 2, 5.80),
        entry("BSD", "Bahamian Dollar", "BSD", "Bahamas", listOf("Bahamas", "الباهاما"), 2, 1.0),
        entry("BTN", "Bhutanese Ngultrum", "BTN", "Bhutan", listOf("Bhutan", "بوتان"), 2, 84.4),
        entry("BWP", "Botswanan Pula", "BWP", "Botswana", listOf("Botswana", "بوتسوانا"), 2, 13.55),
        entry("BYN", "Belarusian Ruble", "BYN", "Belarus", listOf("Belarus", "بيلاروسيا"), 2, 3.27),
        entry("BZD", "Belize Dollar", "BZD", "Belize", listOf("Belize", "بليز"), 2, 2.0),
        entry("CAD", "Canadian Dollar", "CA$", "Canada", listOf("Canada", "كندا"), 2, 1.40),
        entry("CDF", "Congolese Franc", "CDF", "DR Congo", listOf("DR Congo", "Democratic Republic of the Congo", "Congo", "الكونغو"), 2, 2845.0),
        entry("CHF", "Swiss Franc", "CHF", "Switzerland", listOf("Switzerland", "Liechtenstein", "سويسرا"), 2, 0.88),
        entry("CLP", "Chilean Peso", "CLP", "Chile", listOf("Chile", "تشيلي"), 0, 975.0),
        entry("CNY", "Chinese Yuan", "¥", "China", listOf("China", "RMB", "الصين"), 2, 7.23),
        entry("COP", "Colombian Peso", "COP", "Colombia", listOf("Colombia", "كولومبيا"), 2, 4390.0),
        entry("CRC", "Costa Rican Colón", "CRC", "Costa Rica", listOf("Costa Rica", "كوستاريكا"), 2, 512.0),
        entry("CUC", "Cuban Convertible Peso", "CUC", "Cuba", listOf("Cuba", "كوبا"), 2, 1.0),
        entry("CUP", "Cuban Peso", "CUP", "Cuba", listOf("Cuba", "كوبا"), 2, 24.0),
        entry("CVE", "Cape Verdean Escudo", "CVE", "Cape Verde", listOf("Cape Verde", "Cabo Verde", "الرأس الأخضر"), 2, 101.5),
        entry("CZK", "Czech Koruna", "Kč", "Czechia", listOf("Czechia", "Czech Republic", "التشيك"), 2, 23.4),
        entry("DJF", "Djiboutian Franc", "DJF", "Djibouti", listOf("Djibouti", "جيبوتي"), 0, 177.7),
        entry("DKK", "Danish Krone", "DKK", "Denmark", listOf("Denmark", "Greenland", "Faroe Islands", "الدنمارك"), 2, 6.87),
        entry("DOP", "Dominican Peso", "DOP", "Dominican Republic", listOf("Dominican Republic", "الدومينيكان"), 2, 60.2),
        entry("DZD", "Algerian Dinar", "DZD", "Algeria", listOf("Algeria", "الجزائر"), 2, 133.5),
        entry("EGP", "Egyptian Pound", "EGP", "Egypt", listOf("Egypt", "مصر"), 2, 49.5),
        entry("ERN", "Eritrean Nakfa", "ERN", "Eritrea", listOf("Eritrea", "إريتريا"), 2, 15.0),
        entry("ETB", "Ethiopian Birr", "ETB", "Ethiopia", listOf("Ethiopia", "إثيوبيا"), 2, 121.0),
        entry("EUR", "Euro", "€", "Eurozone", listOf("Eurozone", "Germany", "France", "Italy", "Spain", "Netherlands", "Belgium", "Austria", "Portugal", "Ireland", "Greece", "Finland", "أوروبا", "ألمانيا", "فرنسا", "إيطاليا", "إسبانيا"), 2, 0.92),
        entry("FJD", "Fijian Dollar", "FJD", "Fiji", listOf("Fiji", "فيجي"), 2, 2.26),
        entry("FKP", "Falkland Islands Pound", "FKP", "Falkland Islands", listOf("Falkland Islands"), 2, 0.79),
        entry("GBP", "British Pound", "£", "United Kingdom", listOf("United Kingdom", "UK", "Britain", "England", "Scotland", "Wales", "بريطانيا", "المملكة المتحدة", "إنجلترا"), 2, 0.79),
        entry("GEL", "Georgian Lari", "GEL", "Georgia", listOf("Georgia", "جورجيا"), 2, 2.73),
        entry("GGP", "Guernsey Pound", "GGP", "Guernsey", listOf("Guernsey"), 2, 0.79),
        entry("GHS", "Ghanaian Cedi", "GHS", "Ghana", listOf("Ghana", "غانا"), 2, 16.0),
        entry("GIP", "Gibraltar Pound", "GIP", "Gibraltar", listOf("Gibraltar", "جبل طارق"), 2, 0.79),
        entry("GMD", "Gambian Dalasi", "GMD", "Gambia", listOf("Gambia", "غامبيا"), 2, 71.0),
        entry("GNF", "Guinean Franc", "GNF", "Guinea", listOf("Guinea", "غينيا"), 0, 8620.0),
        entry("GTQ", "Guatemalan Quetzal", "GTQ", "Guatemala", listOf("Guatemala", "غواتيمالا"), 2, 7.72),
        entry("GYD", "Guyanaese Dollar", "GYD", "Guyana", listOf("Guyana", "غيانا"), 2, 209.0),
        entry("HKD", "Hong Kong Dollar", "HK$", "Hong Kong", listOf("Hong Kong", "هونغ كونغ"), 2, 7.78),
        entry("HNL", "Honduran Lempira", "HNL", "Honduras", listOf("Honduras", "هندوراس"), 2, 25.1),
        entry("HTG", "Haitian Gourde", "HTG", "Haiti", listOf("Haiti", "هايتي"), 2, 131.5),
        entry("HUF", "Hungarian Forint", "HUF", "Hungary", listOf("Hungary", "المجر", "هنغاريا"), 0, 378.0),
        entry("IDR", "Indonesian Rupiah", "IDR", "Indonesia", listOf("Indonesia", "إندونيسيا"), 0, 15850.0),
        entry("ILS", "Israeli New Shekel", "₪", "Israel", listOf("Israel", "فلسطين"), 2, 3.74),
        entry("IMP", "Isle of Man Pound", "IMP", "Isle of Man", listOf("Isle of Man"), 2, 0.79),
        entry("INR", "Indian Rupee", "₹", "India", listOf("India", "الهند"), 2, 84.4),
        entry("IQD", "Iraqi Dinar", "IQD", "Iraq", listOf("Iraq", "Baghdad", "Erbil", "Basra", "العراق", "عراق", "بغداد", "أربيل", "البصرة"), 0, 1310.0),
        entry("IRR", "Iranian Rial", "IRR", "Iran", listOf("Iran", "إيران"), 0, 42000.0),
        entry("ISK", "Icelandic Króna", "ISK", "Iceland", listOf("Iceland", "أيسلندا"), 0, 138.0),
        entry("JEP", "Jersey Pound", "JEP", "Jersey", listOf("Jersey"), 2, 0.79),
        entry("JMD", "Jamaican Dollar", "JMD", "Jamaica", listOf("Jamaica", "جامايكا"), 2, 158.0),
        entry("JOD", "Jordanian Dinar", "JOD", "Jordan", listOf("Jordan", "Amman", "الأردن", "الاردن", "عمان"), 3, 0.709),
        entry("JPY", "Japanese Yen", "¥", "Japan", listOf("Japan", "Tokyo", "اليابان"), 0, 154.0),
        entry("KES", "Kenyan Shilling", "KES", "Kenya", listOf("Kenya", "كينيا"), 2, 129.0),
        entry("KGS", "Kyrgystani Som", "KGS", "Kyrgyzstan", listOf("Kyrgyzstan", "قيرغيزستان"), 2, 86.2),
        entry("KHR", "Cambodian Riel", "KHR", "Cambodia", listOf("Cambodia", "كمبوديا"), 0, 4065.0),
        entry("KMF", "Comorian Franc", "KMF", "Comoros", listOf("Comoros", "جزر القمر"), 0, 453.0),
        entry("KPW", "North Korean Won", "KPW", "North Korea", listOf("North Korea", "كوريا الشمالية"), 0, 900.0),
        entry("KRW", "South Korean Won", "₩", "South Korea", listOf("South Korea", "Korea", "كوريا", "كوريا الجنوبية"), 0, 1395.0),
        entry("KWD", "Kuwaiti Dinar", "KWD", "Kuwait", listOf("Kuwait", "الكويت", "كويت"), 3, 0.308),
        entry("KYD", "Cayman Islands Dollar", "KYD", "Cayman Islands", listOf("Cayman Islands", "جزر كايمان"), 2, 0.83),
        entry("KZT", "Kazakhstani Tenge", "KZT", "Kazakhstan", listOf("Kazakhstan", "كازاخستان"), 2, 495.0),
        entry("LAK", "Laotian Kip", "LAK", "Laos", listOf("Laos", "لاوس"), 0, 21900.0),
        entry("LBP", "Lebanese Pound", "LBP", "Lebanon", listOf("Lebanon", "Beirut", "لبنان", "بيروت"), 0, 89500.0),
        entry("LKR", "Sri Lankan Rupee", "LKR", "Sri Lanka", listOf("Sri Lanka", "سريلانكا"), 2, 292.0),
        entry("LRD", "Liberian Dollar", "LRD", "Liberia", listOf("Liberia", "ليبيريا"), 2, 191.0),
        entry("LSL", "Lesotho Loti", "LSL", "Lesotho", listOf("Lesotho", "ليسوتو"), 2, 18.0),
        entry("LYD", "Libyan Dinar", "LYD", "Libya", listOf("Libya", "Tripoli", "ليبيا", "طرابلس"), 3, 4.86),
        entry("MAD", "Moroccan Dirham", "MAD", "Morocco", listOf("Morocco", "المغرب", "الرباط", "الدار البيضاء"), 2, 9.95),
        entry("MDL", "Moldovan Leu", "MDL", "Moldova", listOf("Moldova", "مولدوفا"), 2, 18.1),
        entry("MGA", "Malagasy Ariary", "MGA", "Madagascar", listOf("Madagascar", "مدغشقر"), 0, 4630.0),
        entry("MKD", "Macedonian Denar", "MKD", "North Macedonia", listOf("North Macedonia", "Macedonia", "مقدونيا"), 2, 56.8),
        entry("MMK", "Myanmar Kyat", "MMK", "Myanmar", listOf("Myanmar", "Burma", "ميانمار"), 0, 2100.0),
        entry("MNT", "Mongolian Tugrik", "MNT", "Mongolia", listOf("Mongolia", "منغوليا"), 0, 3410.0),
        entry("MOP", "Macanese Pataca", "MOP", "Macau", listOf("Macau", "Macao", "ماكاو"), 2, 8.01),
        entry("MRU", "Mauritanian Ouguiya", "MRU", "Mauritania", listOf("Mauritania", "موريتانيا"), 2, 39.7),
        entry("MUR", "Mauritian Rupee", "MUR", "Mauritius", listOf("Mauritius", "موريشيوس"), 2, 46.5),
        entry("MVR", "Maldivian Rufiyaa", "MVR", "Maldives", listOf("Maldives", "المالديف"), 2, 15.4),
        entry("MWK", "Malawian Kwacha", "MWK", "Malawi", listOf("Malawi", "مالاوي"), 2, 1735.0),
        entry("MXN", "Mexican Peso", "MX$", "Mexico", listOf("Mexico", "المكسيك"), 2, 20.3),
        entry("MYR", "Malaysian Ringgit", "MYR", "Malaysia", listOf("Malaysia", "ماليزيا"), 2, 4.46),
        entry("MZN", "Mozambican Metical", "MZN", "Mozambique", listOf("Mozambique", "موزمبيق"), 2, 63.9),
        entry("NAD", "Namibian Dollar", "NAD", "Namibia", listOf("Namibia", "ناميبيا"), 2, 18.0),
        entry("NGN", "Nigerian Naira", "₦", "Nigeria", listOf("Nigeria", "نيجيريا"), 2, 1665.0),
        entry("NIO", "Nicaraguan Córdoba", "NIO", "Nicaragua", listOf("Nicaragua", "نيكاراغوا"), 2, 36.8),
        entry("NOK", "Norwegian Krone", "NOK", "Norway", listOf("Norway", "النرويج"), 2, 11.0),
        entry("NPR", "Nepalese Rupee", "NPR", "Nepal", listOf("Nepal", "نيبال"), 2, 135.0),
        entry("NZD", "New Zealand Dollar", "NZ$", "New Zealand", listOf("New Zealand", "نيوزيلندا"), 2, 1.69),
        entry("OMR", "Omani Rial", "OMR", "Oman", listOf("Oman", "Muscat", "عمان", "عُمان", "مسقط"), 3, 0.3845),
        entry("PAB", "Panamanian Balboa", "PAB", "Panama", listOf("Panama", "بنما"), 2, 1.0),
        entry("PEN", "Peruvian Sol", "PEN", "Peru", listOf("Peru", "بيرو"), 2, 3.79),
        entry("PGK", "Papua New Guinean Kina", "PGK", "Papua New Guinea", listOf("Papua New Guinea"), 2, 3.98),
        entry("PHP", "Philippine Peso", "₱", "Philippines", listOf("Philippines", "الفلبين"), 2, 58.7),
        entry("PKR", "Pakistani Rupee", "PKR", "Pakistan", listOf("Pakistan", "باكستان"), 2, 278.0),
        entry("PLN", "Polish Zloty", "zł", "Poland", listOf("Poland", "بولندا"), 2, 4.08),
        entry("PYG", "Paraguayan Guarani", "PYG", "Paraguay", listOf("Paraguay", "باراغواي"), 0, 7790.0),
        entry("QAR", "Qatari Riyal", "QAR", "Qatar", listOf("Qatar", "Doha", "قطر", "الدوحة"), 2, 3.64),
        entry("RON", "Romanian Leu", "RON", "Romania", listOf("Romania", "رومانيا"), 2, 4.58),
        entry("RSD", "Serbian Dinar", "RSD", "Serbia", listOf("Serbia", "صربيا"), 2, 108.0),
        entry("RUB", "Russian Ruble", "₽", "Russia", listOf("Russia", "روسيا"), 2, 99.5),
        entry("RWF", "Rwandan Franc", "RWF", "Rwanda", listOf("Rwanda", "رواندا"), 0, 1370.0),
        entry("SAR", "Saudi Riyal", "SAR", "Saudi Arabia", listOf("Saudi Arabia", "KSA", "Riyadh", "Jeddah", "السعودية", "المملكة العربية السعودية", "الرياض", "جدة"), 2, 3.75),
        entry("SBD", "Solomon Islands Dollar", "SBD", "Solomon Islands", listOf("Solomon Islands"), 2, 8.45),
        entry("SCR", "Seychellois Rupee", "SCR", "Seychelles", listOf("Seychelles", "سيشل"), 2, 13.8),
        entry("SDG", "Sudanese Pound", "SDG", "Sudan", listOf("Sudan", "السودان"), 2, 601.0),
        entry("SEK", "Swedish Krona", "SEK", "Sweden", listOf("Sweden", "السويد"), 2, 10.9),
        entry("SGD", "Singapore Dollar", "S$", "Singapore", listOf("Singapore", "سنغافورة"), 2, 1.34),
        entry("SHP", "Saint Helena Pound", "SHP", "Saint Helena", listOf("Saint Helena"), 2, 0.79),
        entry("SLE", "Sierra Leonean Leone", "SLE", "Sierra Leone", listOf("Sierra Leone", "سيراليون"), 2, 22.6),
        entry("SOS", "Somali Shilling", "SOS", "Somalia", listOf("Somalia", "الصومال"), 0, 571.0),
        entry("SRD", "Surinamese Dollar", "SRD", "Suriname", listOf("Suriname", "سورينام"), 2, 35.2),
        entry("SSP", "South Sudanese Pound", "SSP", "South Sudan", listOf("South Sudan", "جنوب السودان"), 2, 3250.0),
        entry("STN", "São Tomé & Príncipe Dobra", "STN", "São Tomé and Príncipe", listOf("São Tomé and Príncipe", "Sao Tome"), 2, 22.6),
        entry("SVC", "Salvadoran Colón", "SVC", "El Salvador", listOf("El Salvador", "السلفادور"), 2, 8.75),
        entry("SYP", "Syrian Pound", "SYP", "Syria", listOf("Syria", "Damascus", "سوريا", "سورية", "دمشق"), 0, 13000.0),
        entry("SZL", "Swazi Lilangeni", "SZL", "Eswatini", listOf("Eswatini", "Swaziland"), 2, 18.0),
        entry("THB", "Thai Baht", "฿", "Thailand", listOf("Thailand", "تايلاند"), 2, 34.8),
        entry("TJS", "Tajikistani Somoni", "TJS", "Tajikistan", listOf("Tajikistan", "طاجيكستان"), 2, 10.65),
        entry("TMT", "Turkmenistani Manat", "TMT", "Turkmenistan", listOf("Turkmenistan", "تركمانستان"), 2, 3.50),
        entry("TND", "Tunisian Dinar", "TND", "Tunisia", listOf("Tunisia", "تونس"), 3, 3.12),
        entry("TOP", "Tongan Paʻanga", "TOP", "Tonga", listOf("Tonga", "تونغا"), 2, 2.38),
        entry("TRY", "Turkish Lira", "₺", "Turkey", listOf("Turkey", "Türkiye", "Turkiye", "تركيا"), 2, 34.4),
        entry("TTD", "Trinidad & Tobago Dollar", "TTD", "Trinidad and Tobago", listOf("Trinidad and Tobago", "ترينيداد وتوباغو"), 2, 6.78),
        entry("TWD", "New Taiwan Dollar", "NT$", "Taiwan", listOf("Taiwan", "تايوان"), 2, 32.5),
        entry("TZS", "Tanzanian Shilling", "TZS", "Tanzania", listOf("Tanzania", "تنزانيا"), 0, 2650.0),
        entry("UAH", "Ukrainian Hryvnia", "₴", "Ukraine", listOf("Ukraine", "أوكرانيا"), 2, 41.3),
        entry("UGX", "Ugandan Shilling", "UGX", "Uganda", listOf("Uganda", "أوغندا"), 0, 3675.0),
        entry("USD", "US Dollar", "$", "United States", listOf("United States", "USA", "America", "United States of America", "أمريكا", "الولايات المتحدة"), 2, 1.0),
        entry("UYU", "Uruguayan Peso", "UYU", "Uruguay", listOf("Uruguay", "أوروغواي"), 2, 42.3),
        entry("UZS", "Uzbekistani Som", "UZS", "Uzbekistan", listOf("Uzbekistan", "أوزبكستان"), 0, 12800.0),
        entry("VES", "Venezuelan Bolívar", "VES", "Venezuela", listOf("Venezuela", "فنزويلا"), 2, 45.2),
        entry("VND", "Vietnamese Dong", "₫", "Vietnam", listOf("Vietnam", "فيتنام"), 0, 25350.0),
        entry("VUV", "Vanuatu Vatu", "VUV", "Vanuatu", listOf("Vanuatu", "فانواتو"), 0, 120.0),
        entry("WST", "Samoan Tala", "WST", "Samoa", listOf("Samoa", "ساموا"), 2, 2.77),
        entry("XAF", "Central African CFA Franc", "XAF", "Central Africa", listOf("Cameroon", "Chad", "Gabon", "Congo", "الكاميرون", "تشاد", "الغابون"), 0, 603.0),
        entry("XCD", "East Caribbean Dollar", "XCD", "Eastern Caribbean", listOf("Eastern Caribbean", "Antigua", "Dominica", "Grenada", "Saint Lucia"), 2, 2.70),
        entry("XOF", "West African CFA Franc", "XOF", "West Africa", listOf("Senegal", "Ivory Coast", "Mali", "Burkina Faso", "Niger", "السنغال", "ساحل العاج", "مالي"), 0, 603.0),
        entry("XPF", "CFP Franc", "XPF", "French Polynesia", listOf("French Polynesia", "New Caledonia"), 0, 110.0),
        entry("YER", "Yemeni Rial", "YER", "Yemen", listOf("Yemen", "Sanaa", "اليمن", "صنعاء"), 0, 250.0),
        entry("ZAR", "South African Rand", "ZAR", "South Africa", listOf("South Africa", "جنوب أفريقيا"), 2, 18.0),
        entry("ZMW", "Zambian Kwacha", "ZMW", "Zambia", listOf("Zambia", "زامبيا"), 2, 27.1),
        entry("ZWG", "Zimbabwe Gold", "ZWG", "Zimbabwe", listOf("Zimbabwe", "زيمبابوي"), 2, 25.5),
        entry("ZWL", "Zimbabwean Dollar", "ZWL", "Zimbabwe", listOf("Zimbabwe", "زيمبابوي"), 2, 25.5)
    )

    val ALL_CURRENCIES: List<CurrencyInfo> = ENTRIES
        .map { it.info }
        .sortedBy { it.name }

    val FALLBACK_USD_RATES: Map<String, Double> = ENTRIES.associate { it.info.code to it.usdRate }

    private val BY_CODE: Map<String, CurrencyInfo> = ENTRIES.associate { it.info.code to it.info }

    private val COUNTRY_TO_CURRENCY: Map<String, String> = mapOf(
        "US" to "USD",
        "IQ" to "IQD",
        "SA" to "SAR",
        "KW" to "KWD",
        "JO" to "JOD",
        "AE" to "AED",
        "QA" to "QAR",
        "BH" to "BHD",
        "OM" to "OMR",
        "EG" to "EGP",
        "LB" to "LBP",
        "SY" to "SYP",
        "MA" to "MAD",
        "DZ" to "DZD",
        "TN" to "TND",
        "LY" to "LYD",
        "YE" to "YER",
        "SD" to "SDG",
        "GB" to "GBP",
        "TR" to "TRY",
        "JP" to "JPY",
        "KR" to "KRW",
        "CN" to "CNY",
        "CA" to "CAD",
        "AU" to "AUD",
        "NZ" to "NZD",
        "SG" to "SGD",
        "HK" to "HKD",
        "TW" to "TWD",
        "IN" to "INR",
        "BR" to "BRL",
        "MX" to "MXN",
        "AR" to "ARS",
        "CL" to "CLP",
        "CO" to "COP",
        "PE" to "PEN",
        "PL" to "PLN",
        "CZ" to "CZK",
        "HU" to "HUF",
        "RO" to "RON",
        "BG" to "BGN",
        "RS" to "RSD",
        "UA" to "UAH",
        "RU" to "RUB",
        "CH" to "CHF",
        "SE" to "SEK",
        "NO" to "NOK",
        "DK" to "DKK",
        "IS" to "ISK",
        "ID" to "IDR",
        "MY" to "MYR",
        "TH" to "THB",
        "VN" to "VND",
        "PH" to "PHP",
        "PK" to "PKR",
        "BD" to "BDT",
        "ZA" to "ZAR",
        "NG" to "NGN",
        "IL" to "ILS",
        "KZ" to "KZT",
        "GE" to "GEL",
        "DE" to "EUR",
        "FR" to "EUR",
        "ES" to "EUR",
        "IT" to "EUR",
        "NL" to "EUR",
        "BE" to "EUR",
        "AT" to "EUR",
        "PT" to "EUR",
        "IE" to "EUR",
        "GR" to "EUR",
        "FI" to "EUR",
        "SK" to "EUR",
        "SI" to "EUR",
        "EE" to "EUR",
        "LV" to "EUR",
        "LT" to "EUR",
        "LU" to "EUR",
        "MT" to "EUR",
        "CY" to "EUR",
        "HR" to "EUR"
    )

    fun findByCode(code: String): CurrencyInfo? {
        val norm = code.trim().uppercase(Locale.US)
        if (norm.isEmpty()) return null
        return BY_CODE[norm]
    }

    fun currencyCodeForCountry(countryCode: String?): String {
        val norm = countryCode?.trim()?.uppercase(Locale.US).orEmpty()
        return COUNTRY_TO_CURRENCY[norm] ?: "USD"
    }

    fun search(query: String): List<CurrencyInfo> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return ALL_CURRENCIES
        val lower = trimmed.lowercase(Locale.ROOT)
        val upper = trimmed.uppercase(Locale.US)

        val scored = ArrayList<Pair<Int, CurrencyInfo>>()
        for (info in ALL_CURRENCIES) {
            val score = matchScore(info, lower, upper)
            if (score > 0) {
                scored += score to info
            }
        }
        return scored
            .sortedWith(compareByDescending<Pair<Int, CurrencyInfo>> { it.first }.thenBy { it.second.name })
            .map { it.second }
    }

    private fun matchScore(info: CurrencyInfo, lower: String, upper: String): Int {
        if (info.code == upper) return 100
        if (info.code.startsWith(upper)) return 90
        if (info.primaryCountry.lowercase(Locale.ROOT) == lower) return 85
        if (info.countries.any { it.lowercase(Locale.ROOT) == lower }) return 80
        if (info.name.lowercase(Locale.ROOT).startsWith(lower)) return 70
        if (info.primaryCountry.lowercase(Locale.ROOT).startsWith(lower)) return 65
        if (info.countries.any { it.lowercase(Locale.ROOT).startsWith(lower) }) return 60
        if (info.name.lowercase(Locale.ROOT).contains(lower)) return 50
        if (info.symbol.lowercase(Locale.ROOT) == lower) return 45
        if (info.countries.any { it.lowercase(Locale.ROOT).contains(lower) }) return 40
        if (info.code.contains(upper)) return 30
        return 0
    }

    private fun entry(
        code: String,
        name: String,
        symbol: String,
        primaryCountry: String,
        countries: List<String>,
        fractionDigits: Int,
        usdRate: Double
    ): CurrencyEntry = CurrencyEntry(
        info = CurrencyInfo(
            code = code,
            name = name,
            symbol = symbol,
            primaryCountry = primaryCountry,
            countries = countries,
            fractionDigits = fractionDigits
        ),
        usdRate = usdRate
    )
}
