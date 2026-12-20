package me.Beheld.hexedAlpha.core.lore;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

/**
 * The single place that defines each hex's accent color. The accent drives that hex's lore section
 * headers so every item reads with one consistent color identity.
 */
public final class HexColors {

    public static final TextColor STRENGTH = NamedTextColor.DARK_RED;
    public static final TextColor ICE = NamedTextColor.AQUA;
    public static final TextColor SCULK = NamedTextColor.DARK_AQUA;
    /**
     * Yellow, shared with {@link #FULMINARE}. The two hexes are told apart by name rather than by
     * colour on the action bar and in lore headers.
     */
    public static final TextColor SPEED = NamedTextColor.YELLOW;
    public static final TextColor CREEPER = NamedTextColor.GREEN;
    public static final TextColor FULMINARE = NamedTextColor.YELLOW;
    public static final TextColor ALTUM = NamedTextColor.BLUE;
    public static final TextColor INCENDIUM = NamedTextColor.GOLD;
    public static final TextColor SANGUIS = TextColor.color(0x8B0000);
    public static final TextColor ARANEA = TextColor.color(0xD8CFE8);
    public static final TextColor LUX = TextColor.color(0xFFF7D1);
    public static final TextColor GRAVITAS = TextColor.color(0xB8B8C8);
    public static final TextColor TEMPUS = TextColor.color(0xE8D5A3);
    public static final TextColor PALLOR = TextColor.color(0xE3E1DC);
    public static final TextColor AURUM = TextColor.color(0xFFE27A);
    public static final TextColor SPECULUM = TextColor.color(0xE6F7FF);
    public static final TextColor VORAX = TextColor.color(0xB5651D);
    public static final TextColor AUGURIUM = TextColor.color(0xC77DFF);
    public static final TextColor VINCULUM = TextColor.color(0x7FF2E6);
    public static final TextColor PERSONA = TextColor.color(0xF4F1DE);
    public static final TextColor HASTA = TextColor.color(0xCFD8E3);
    public static final TextColor AEGIS = TextColor.color(0xE3E3E3);

    private HexColors() {
    }
}
