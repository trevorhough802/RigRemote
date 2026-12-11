package app.rigremote.protocol

enum class LightCategory { OFF, SOLID, THEME, CHRISTMAS, HALLOWEEN, UNKNOWN }

/**
 * @param colors approximate preview colors (ARGB) for the UI only; the device decides what it really shows.
 */
data class LightMode(val id: Int, val name: String, val category: LightCategory, val colors: List<Long>)

object LightModes {
    const val MAX_ID = 37

    val all: List<LightMode> = listOf(
        LightMode(0, "Stealth", LightCategory.OFF, listOf(0xFF202020)),
        LightMode(1, "Calm", LightCategory.THEME, listOf(0xFF8FB8FF, 0xFFE0C8FF)),
        LightMode(2, "Purple", LightCategory.SOLID, listOf(0xFF8E44EC)),
        LightMode(3, "Blue", LightCategory.SOLID, listOf(0xFF2E6BFF)),
        LightMode(4, "Cyan", LightCategory.SOLID, listOf(0xFF1FD6E6)),
        LightMode(5, "Green", LightCategory.SOLID, listOf(0xFF2BD15A)),
        LightMode(6, "Yellow", LightCategory.SOLID, listOf(0xFFFFD83A)),
        LightMode(7, "Orange", LightCategory.SOLID, listOf(0xFFFF8A1F)),
        LightMode(8, "Red", LightCategory.SOLID, listOf(0xFFFF2D2D)),
        LightMode(9, "Pink", LightCategory.SOLID, listOf(0xFFFF5FB8)),
        LightMode(10, "Cali Sunset", LightCategory.THEME, listOf(0xFFFF7A3D, 0xFFFF3D7F, 0xFF9C3DFF)),
        LightMode(11, "Purple Haze", LightCategory.THEME, listOf(0xFF7B2FFF, 0xFFC86BFF)),
        LightMode(12, "Northern Lights", LightCategory.THEME, listOf(0xFF2BFFA0, 0xFF2B8CFF, 0xFF8E44EC)),
        LightMode(13, "Vegas Nights", LightCategory.THEME, listOf(0xFFFF2DA0, 0xFFFFD83A, 0xFF2E6BFF)),
        LightMode(14, "Blue Dream", LightCategory.THEME, listOf(0xFF2E6BFF, 0xFF8FB8FF)),
        LightMode(15, "Strawberry Cough", LightCategory.THEME, listOf(0xFFFF2D55, 0xFFFF8FA8)),
        LightMode(16, "Florida Groves", LightCategory.THEME, listOf(0xFFFF8A1F, 0xFF2BD15A)),
        LightMode(17, "Lime Light", LightCategory.THEME, listOf(0xFFB6FF2B, 0xFF2BD15A)),
        LightMode(18, "Candy Cane", LightCategory.CHRISTMAS, listOf(0xFFFF2D2D, 0xFFFFFFFF)),
        LightMode(19, "Deck the Halls", LightCategory.CHRISTMAS, listOf(0xFF1FA34A, 0xFFFF2D2D, 0xFFFFD83A)),
        LightMode(20, "Mode 20", LightCategory.UNKNOWN, listOf(0xFF555555)),
        LightMode(21, "Mode 21", LightCategory.UNKNOWN, listOf(0xFF555555)),
        LightMode(22, "Mode 22", LightCategory.UNKNOWN, listOf(0xFF555555)),
        LightMode(23, "Mode 23", LightCategory.UNKNOWN, listOf(0xFF555555)),
        LightMode(24, "Blue Cheese", LightCategory.THEME, listOf(0xFF2E6BFF, 0xFFFFF3C4)),
        LightMode(25, "Golden Goat", LightCategory.THEME, listOf(0xFFFFC21F, 0xFFFF8A1F)),
        LightMode(26, "Grape Ape", LightCategory.THEME, listOf(0xFF6A1FD6, 0xFF2BD15A)),
        LightMode(27, "Miami Vice", LightCategory.THEME, listOf(0xFFFF5FB8, 0xFF1FD6E6)),
        LightMode(28, "Purple Urkle", LightCategory.THEME, listOf(0xFF8E44EC, 0xFF3D1F7A)),
        LightMode(29, "Candy Corn", LightCategory.HALLOWEEN, listOf(0xFFFFD83A, 0xFFFF8A1F, 0xFFFFFFFF)),
        LightMode(30, "Redrum", LightCategory.HALLOWEEN, listOf(0xFFB00000, 0xFF300000)),
        LightMode(31, "Skull & Bones", LightCategory.HALLOWEEN, listOf(0xFFFFFFFF, 0xFF404040)),
        LightMode(32, "Witches Brew", LightCategory.HALLOWEEN, listOf(0xFF2BD15A, 0xFF8E44EC)),
        LightMode(33, "Jack-O-Lantern", LightCategory.HALLOWEEN, listOf(0xFFFF8A1F, 0xFF202020)),
        LightMode(34, "Poinsettia", LightCategory.CHRISTMAS, listOf(0xFFD6001C, 0xFF1FA34A)),
        LightMode(35, "Icicles", LightCategory.CHRISTMAS, listOf(0xFFBFEFFF, 0xFFFFFFFF)),
        LightMode(36, "Sleigh Bells", LightCategory.CHRISTMAS, listOf(0xFFFFD83A, 0xFFFF2D2D)),
        LightMode(37, "Wintergreen", LightCategory.CHRISTMAS, listOf(0xFF1FA34A, 0xFFBFEFFF)),
    )

    fun byId(id: Int): LightMode? = all.firstOrNull { it.id == id }
    fun name(id: Int): String = byId(id)?.name ?: "Mode $id"
}
