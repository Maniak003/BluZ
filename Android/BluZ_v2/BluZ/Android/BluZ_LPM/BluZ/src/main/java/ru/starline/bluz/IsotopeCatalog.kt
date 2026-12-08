package ru.starline.bluz

/**
 * Встроенный справочник γ-изотопов (Cs-137, K-40, Co-60, Am-241, Ra-226 и др.).
 *
 * Для каждого — энергия пика в кэВ, название и (опционально) удельная активность для расчёта
 * количества Бк в источнике через площадь пика. Захардкожен, не загружается с диска или сервера.
 */
object IsotopeCatalog {
    /** Допуск поиска по энергии, кэВ (границы не включаются). */
    private const val SEARCH_DELTA_KEV = 3

    private val isotopes = listOf(
        HistoryCursorIsotope(26, "Am-241", 0),
        HistoryCursorIsotope(30, "I-131", 0),
        HistoryCursorIsotope(32, "Cs-137, Ba-137", 0),
        HistoryCursorIsotope(35, "I-125", 0),
        HistoryCursorIsotope(55, "Lu-176", 0),
        HistoryCursorIsotope(59, "Am-241", 0),
        HistoryCursorIsotope(75, "Pa-234m, U-238", 0),
        HistoryCursorIsotope(81, "Xe-133", 0),
        HistoryCursorIsotope(141, "Tc-99", 0),
        HistoryCursorIsotope(160, "I-123", 0),
        HistoryCursorIsotope(171, "In-111", 0),
        HistoryCursorIsotope(186, "Ra-226, Bi-214, Pb-214", 0),
        HistoryCursorIsotope(190, "U-235, U-238, Pa-234m", 0),
        HistoryCursorIsotope(202, "Lu-176", 0),
        HistoryCursorIsotope(208, "Lu-177", 0),
        HistoryCursorIsotope(238, "Th-232, Ac-228, Tl-208", 0),
        HistoryCursorIsotope(242, "Ra-226, Pb-214, Bi-214", 0),
        HistoryCursorIsotope(245, "In-111", 0),
        HistoryCursorIsotope(295, "Ra-226, Pb-214, Bi-214", 0),
        HistoryCursorIsotope(296, "Ir-192", 0),
        HistoryCursorIsotope(307, "Lu-176", 0),
        HistoryCursorIsotope(308, "Ir-192", 0),
        HistoryCursorIsotope(317, "Ir-192", 0),
        HistoryCursorIsotope(338, "Pb-212, Th-232, Ac-228, Tl-208", 0),
        HistoryCursorIsotope(351, "Ra-226, Pb-214, Bi-214", 0),
        HistoryCursorIsotope(364, "I-131", 0),
        HistoryCursorIsotope(392, "In-113m", 0),
        HistoryCursorIsotope(412, "Au-198", 0),
        HistoryCursorIsotope(468, "Ir-192", 0),
        HistoryCursorIsotope(511, "Annihilation", 0),
        HistoryCursorIsotope(538, "Pb-212,Th-232,Ac-228", 0),
        HistoryCursorIsotope(583, "Tl-208, Th-232, Ac-228", 0),
        HistoryCursorIsotope(609, "Ra-226, Pb-214, Bi-214", 0),
        HistoryCursorIsotope(662, "Ba-137, Cs-137", 1683),
        HistoryCursorIsotope(750, "U-238, U-235, Pa-234m", 0),
        HistoryCursorIsotope(911, "Th-232, Pb-212, Ac-228, Tl-208", 0),
        HistoryCursorIsotope(920, "Tl-20", 0),
        HistoryCursorIsotope(1001, "U-238, U-235, Pa-234m", 0),
        HistoryCursorIsotope(1120, "Ra-226, Pb-214, Bi-214", 0),
        HistoryCursorIsotope(1173, "Co-60", 0),
        HistoryCursorIsotope(1332, "Co-60", 0),
        HistoryCursorIsotope(1460, "K-40", 0),
        HistoryCursorIsotope(1588, "Th-232, Ac-228", 0),
        HistoryCursorIsotope(1600, "Th-232, Pb-212, Ac-228, Tl-208", 0),
        HistoryCursorIsotope(1760, "Ra-226, Pb-214, Bi-214", 0),
        HistoryCursorIsotope(2200, "Ra-226, Pb-214, Bi-214", 0),
        HistoryCursorIsotope(2614, "Th-232, Pb-212, Ac-228, Tl-208", 0),
    )

    /**
     * Ищет первый изотоп в справочнике с энергией в пределах ±[SEARCH_DELTA_KEV] от [energyKev].
     * Если не найден — возвращает заглушку с `energy == 0`.
     */
    fun find(energyKev: Int): HistoryCursorIsotope =
        isotopes.firstOrNull { it.energy > energyKev - SEARCH_DELTA_KEV && it.energy < energyKev + SEARCH_DELTA_KEV }
            ?: HistoryCursorIsotope(0, "", 0)
}
