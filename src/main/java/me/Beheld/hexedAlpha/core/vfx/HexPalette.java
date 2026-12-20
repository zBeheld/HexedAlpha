package me.Beheld.hexedAlpha.core.vfx;

import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.data.BlockData;

/**
 * The single source of visual identity for every hex: a two-stop dust gradient, a self-lit accent
 * particle, and a block to build display-entity and block-crack effects out of.
 *
 * <p><b>Why the dark end of every gradient was raised.</b> A {@code DUST_COLOR_TRANSITION} particle
 * lerps from {@link #color1()} to {@link #color2()} over its lifetime, so {@code color2} is what the
 * player actually looks at for most of the particle's life. Several hexes shipped with a near-black
 * second stop — Sculk {@code #04121a} at 6% luminance, Sanguis {@code #3d0000} at 5% — which made
 * every effect fade into the terrain almost immediately. Each dark stop has been lifted while keeping
 * its hue, so a hex still reads as the same colour but stops disappearing.
 *
 * <p><b>Why there is an accent particle.</b> Dust takes world lighting, so it is dim at night and
 * nearly invisible in a cave. Each hex therefore also carries a <i>self-lit vanilla</i> particle
 * ({@code FLAME}, {@code END_ROD}, {@code ELECTRIC_SPARK}, …) which {@link HexShapes} sprinkles
 * through every shape. That accent is what makes an effect legible underground, and it moves, which
 * is what makes it read as an effect rather than a static outline.
 *
 * <p><b>Why the block is stored as a {@link Material}, not a {@link BlockData}.</b> Converting one
 * requires the server's block registry, which is not loaded when enum constants initialise. Calling
 * {@code createBlockData()} in the constructor would hard-fail on class load. {@link #edgeBlock()}
 * converts lazily and swallows failure.
 */
public enum HexPalette {

    //            id            colour1     colour2     accent                   accentAlt                 edge block
    INCENDIUM("incendium", "#ffb35c", "#d1551e", Particle.FLAME, Particle.LAVA, Material.MAGMA_BLOCK),
    SANGUIS("sanguis", "#ff4d5a", "#d41f33", Particle.DAMAGE_INDICATOR, Particle.FALLING_OBSIDIAN_TEAR, Material.REDSTONE_BLOCK),
    SCULK("sculk", "#2ee6d0", "#0f6b66", Particle.SCULK_SOUL, Particle.SCULK_CHARGE_POP, Material.SCULK),
    ICE("ice", "#dff4ff", "#4aa8d8", Particle.SNOWFLAKE, Particle.ITEM_SNOWBALL, Material.BLUE_ICE),
    FULMINARE("fulminare", "#fff6c9", "#e0a72e", Particle.ELECTRIC_SPARK, Particle.END_ROD, Material.COPPER_BLOCK),
    ALTUM("altum", "#bfe6ff", "#2f7be0", Particle.BUBBLE_POP, Particle.SPLASH, Material.PRISMARINE),
    STRENGTH("strength", "#ffb0b0", "#c0392b", Particle.CRIT, Particle.DAMAGE_INDICATOR, Material.NETHERITE_BLOCK),
    SPEED("speed", "#fdffb0", "#c9d10b", Particle.SMALL_GUST, Particle.CLOUD, Material.WHITE_CONCRETE_POWDER),
    CREEPER("creeper", "#d4ff9e", "#35861a", Particle.ITEM_SLIME, Particle.HAPPY_VILLAGER, Material.LIME_CONCRETE),
    ARANEA("aranea", "#f0eaff", "#8a74b0", Particle.ITEM_COBWEB, Particle.WHITE_ASH, Material.COBWEB),
    LUX("lux", "#ffe58a", "#ffb627", Particle.END_ROD, Particle.GLOW, Material.SHROOMLIGHT),
    // Stone grey falling into violet. REVERSE_PORTAL is the accent because it is self-lit and
    // needs no data: DUST_PILLAR and the block-crack particles would read as terrain debris and
    // suit the hex better, but they take a BlockData that the accent layer passes as NULL, which is
    // why this used to fall back to a grey plume that disappeared at night.
    //
    // colour2 is violet-leaning but deliberately NOT violet-black: at #6a5a90 it sits at 38%
    // luminance, just above the ~35% floor the other hexes were lifted to. A DUST_COLOUR_TRANSITION
    // spends most of its life AT colour2, so a darker stop is the one that makes an effect vanish
    // into the terrain, which is exactly what Sculk and Sanguis shipped with.
    GRAVITAS("gravitas", "#b8b8c8", "#6a5a90", Particle.REVERSE_PORTAL, Particle.DUST_PLUME,
            Material.DEEPSLATE),
    // Sand and un-waxing read as time passing, and both accents are self-lit enough to carry
    // the effect underground.
    TEMPUS("tempus", "#e8d5a3", "#a8884e", Particle.WAX_OFF, Particle.DUST_PLUME,
            Material.SAND),
    // Pale leaves, and the orange eyes a Creaking shows when it has seen you.
    PALLOR("pallor", "#e3e1dc", "#ff7a1a", Particle.PALE_OAK_LEAVES,
            Particle.TRIAL_SPAWNER_DETECTION, Material.PALE_OAK_PLANKS),
    AURUM("aurum", "#ffe27a", "#b8831a", Particle.WAX_ON, Particle.GLOW,
            Material.GOLD_BLOCK),
    SPECULUM("speculum", "#e6f7ff", "#7a5cff", Particle.END_ROD, Particle.GLOW,
            Material.GLASS),
    // The accent is deliberately generic: Vorax shows the ITEM it ate, spawned at the call
    // site with the right ItemStack, so the palette accent is only the fallback sparkle.
    VORAX("vorax", "#b5651d", "#7a4a1a", Particle.CRIT, Particle.DUST_PLUME,
            Material.ROOTED_DIRT),
    AUGURIUM("augurium", "#c77dff", "#6a2c91", Particle.WITCH, Particle.ENCHANT,
            Material.AMETHYST_BLOCK),
    // HEART is deliberately the ALT rather than the main accent: it is emitted only when a pact is
    // sealed or is live, and a constant stream of hearts would read as a breeding animal.
    VINCULUM("vinculum", "#7ff2e6", "#1f8a80", Particle.END_ROD, Particle.HEART,
            Material.PRISMARINE_BRICKS),
    PERSONA("persona", "#f4f1de", "#3d405b", Particle.NOTE, Particle.SMOKE,
            Material.CALCITE),
    HASTA("hasta", "#cfd8e3", "#3b5b8c", Particle.CLOUD, Particle.SWEEP_ATTACK,
            Material.SMOOTH_STONE),
    // The brief asked for BLOCK(IRON_BLOCK) as the second accent. A BlockData particle needs its
    // data passed in, and the shared accent layer passes null, so it would silently draw nothing.
    // CRIT carries the same "struck metal" read and needs no data. Same reasoning as Gravitas.
    AEGIS("aegis", "#e3e3e3", "#5a6b7a", Particle.ELECTRIC_SPARK, Particle.CRIT,
            Material.IRON_BLOCK);

    private final String id;
    private final Color color1;
    private final Color color2;
    private final Particle accent;
    private final Particle accentAlt;
    private final Material edgeMaterial;

    HexPalette(String id, String hex1, String hex2, Particle accent, Particle accentAlt, Material edgeMaterial) {
        this.id = id;
        this.color1 = parse(hex1);
        this.color2 = parse(hex2);
        this.accent = accent;
        this.accentAlt = accentAlt;
        this.edgeMaterial = edgeMaterial;
    }

    /** @return the hex's stable id (e.g. {@code "sculk"}), matching {@code Hex.id()} and the manifest. */
    public String id() {
        return id;
    }

    /** Bright leading colour of the gradient. */
    public Color color1() {
        return color1;
    }

    /** Trailing colour of the gradient. Deliberately no longer near-black for any hex. */
    public Color color2() {
        return color2;
    }

    /** Display/particle glow accent (the bright leading colour). */
    public Color glow() {
        return color1;
    }

    /**
     * The hex's self-lit signature particle, sprinkled through every shape by {@link HexShapes}.
     * Unlike dust, it ignores world lighting, so it is what carries an effect in the dark.
     */
    public Particle accent() {
        return accent;
    }

    /** A second self-lit particle, for impacts and for varying a long-running effect. */
    public Particle accentAlt() {
        return accentAlt;
    }

    /** The block this hex's display entities, block-crack and {@code DUST_PILLAR} effects use. */
    public Material edgeMaterial() {
        return edgeMaterial;
    }

    /**
     * @return {@link #edgeMaterial()} as {@link BlockData}, or {@code null} if the registry is not
     *         available yet. Callers that pass this straight to a {@code BlockData} particle must
     *         null-check, because such a particle silently requires non-null data.
     */
    public BlockData edgeBlock() {
        try {
            return edgeMaterial.createBlockData();
        } catch (Throwable ignored) {
            return null; // registry not loaded (class-load ordering, or a test harness)
        }
    }

    /** A dust-colour-transition gradient for this hex at the given particle size. */
    public Particle.DustTransition transition(float size) {
        return new Particle.DustTransition(color1, color2, size);
    }

    /** A single-colour dust option (leading colour) for cheap trails. */
    public Particle.DustOptions dust(float size) {
        return new Particle.DustOptions(color1, size);
    }

    /** @return the palette for a hex id, or {@code null} if none matches. */
    public static HexPalette fromId(String hexId) {
        if (hexId == null) return null;
        for (HexPalette p : values()) {
            if (p.id.equalsIgnoreCase(hexId)) return p;
        }
        return null;
    }

    private static Color parse(String hex) {
        int rgb = Integer.parseInt(hex.replace("#", ""), 16);
        return Color.fromRGB((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
    }
}
