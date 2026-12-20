# Resource Pack Debug Guide

## Overview
This guide will help you test and debug the custom model resource pack for the Frost Blade.

## Prerequisites
1. Plugin compiled and installed: `target/HexedAlpha-1.0-SNAPSHOT.jar`
2. Resource pack created: `HexedAlphaResourcePack.zip`
3. Server running Minecraft 1.21.4+

## Installation

### Step 1: Install Plugin
Copy `target/HexedAlpha-1.0-SNAPSHOT.jar` to your server's `plugins` folder and restart the server.

### Step 2: Install Resource Pack
Copy `HexedAlphaResourcePack.zip` to your Minecraft resource pack folder:
- **Windows**: `%appdata%\.minecraft\resourcepacks\`
- **Mac**: `~/Library/Application Support/minecraft/resourcepacks/`
- **Linux**: `~/.minecraft/resourcepacks/`

### Step 3: Enable Resource Pack
1. In Minecraft, go to **Options → Resource Packs**
2. Move "HexedAlpha Resource Pack" to the **TOP** of the enabled packs list
3. Click **Done** and wait for it to reload
4. Press **F3+T** to force reload all resource packs

## Debug Commands

### Command: `/hexdebug testmodel`
**What it does:** Gives you a diamond sword with `custom_model_data: 1`

**Expected behavior:**
- If resource pack is loaded: You should see the Frost Blade 3D model
- If resource pack is NOT loaded: You'll see a vanilla diamond sword

**How to use:**
```
/hexdebug testmodel
```

**Check the console for:**
```
[HexedAlpha DEBUG] Gave test sword to <player>
[HexedAlpha DEBUG] CustomModelData: 1
```

---

### Command: `/hexdebug checkitem`
**What it does:** Shows detailed information about the item you're holding

**Expected output:**
```
=== DEBUG: Held Item Check ===
Material: DIAMOND_SWORD
Has ItemMeta: true
CustomModelData: 1
Display Name: Test Frost Blade (Model Data: 1)
```

**How to use:**
1. Hold the Frost Blade in your main hand
2. Run: `/hexdebug checkitem`

---

### Command: `/hexdebug give`
**What it does:** Gives you 3 test swords with model data 1, 2, and 3

**Expected behavior:**
- Sword 1: Should show Frost Blade model (if pack works)
- Sword 2 & 3: Should show vanilla diamond sword (no model defined)

**How to use:**
```
/hexdebug give
```

## Testing Workflow

### Test 1: Basic Model Loading
1. Run `/hexdebug testmodel`
2. Check if you see the Frost Blade model
3. **If YES**: Resource pack is working! Move to Test 2
4. **If NO**: Resource pack is not loading. Check Troubleshooting section

### Test 2: Plugin Integration
1. Run `/getfrosthex` to get the hex item
2. Combine it with a diamond sword in an anvil
3. Check if the result shows the Frost Blade model
4. Run `/hexdebug checkitem` to verify the custom model data

### Test 3: Multiple Model Data Values
1. Run `/hexdebug give`
2. Check each sword (1, 2, 3)
3. Only sword 1 should show the custom model

## Troubleshooting

### Problem: Resource pack not showing in Minecraft
**Solutions:**
1. Verify the zip file is in the correct folder
2. Check that `pack.mcmeta` has `pack_format: 47`
3. Ensure the zip contains:
   - `pack.mcmeta` (at root)
   - `assets/minecraft/items/diamond_sword.json`
   - `assets/minecraft/models/item/frost_blade.json`
   - `assets/minecraft/textures/item/frost_blade.png`

### Problem: Vanilla diamond sword shows instead of Frost Blade
**Solutions:**
1. Check resource pack is enabled and at the TOP of the list
2. Press **F3+T** to reload
3. Verify the model file has `format_version: "1.9.0"`
4. Check that texture references use `item/frost_blade` (not just `frost_blade`)

### Problem: Model shows but texture is missing (purple/black squares)
**Solutions:**
1. Verify texture file exists at `assets/minecraft/textures/item/frost_blade.png`
2. Check texture is 64x64 pixels (matching `texture_size: [64, 64]`)
3. Ensure UV coordinates in model match the texture layout

### Problem: Custom model data is 0 or not set
**Solutions:**
1. Check console logs when creating the item
2. Verify the plugin is setting `setCustomModelData(1)`
3. Run `/hexdebug checkitem` to verify

## Console Debug Output

When the plugin creates a Frost Blade, you should see:
```
[HexedAlpha DEBUG] Created Ice Hex Item:
  Material: DIAMOND_SWORD
  CustomModelData: 1
  Has ICE_HEX_KEY: true
  Display Name: Frost Blade
```

## Resource Pack Structure Verification

The zip file should contain exactly:
```
HexedAlphaResourcePack.zip
├── pack.mcmeta
└── assets/
    └── minecraft/
        ├── items/
        │   └── diamond_sword.json
        ├── models/
        │   └── item/
        │       └── frost_blade.json
        └── textures/
            └── item/
                └── frost_blade.png
```

**To verify:**
1. Extract the zip to a temporary folder
2. Check all files are present
3. Verify JSON syntax is valid
4. Check texture file exists and is a valid PNG

## JSON Validation

### Validate items/diamond_sword.json
Should contain:
```json
{
    "model": {
        "type": "minecraft:range_dispatch",
        "property": "minecraft:custom_model_data",
        "entries": [
            {
                "threshold": 1,
                "model": {
                    "type": "model",
                    "model": "item/frost_blade"
                }
            }
        ],
        "fallback": {
            "type": "model",
            "model": "minecraft:item/diamond_sword"
        }
    }
}
```

### Validate models/item/frost_blade.json
Should contain:
```json
{
    "format_version": "1.9.0",
    "credit": "Made with Blockbench",
    "texture_size": [64, 64],
    "textures": {
        "3": "item/frost_blade"
    },
    "elements": [
        // ... model data ...
    ]
}
```

**Important:** The texture reference must be `"3": "item/frost_blade"` (with `item/` prefix)

## Permission Setup

The debug command requires permission: `HexedAlpha.DebugCommand`

**To grant permission:**
- **Op players**: Automatically have all permissions
- **Permission plugins**: Add `HexedAlpha.DebugCommand` to the player's permissions

## Quick Checklist

- [ ] Plugin JAR is in `plugins` folder
- [ ] Server is running Minecraft 1.21.4+
- [ ] Resource pack zip is in `resourcepacks` folder
- [ ] Resource pack is enabled in Minecraft
- [ ] Resource pack is at the TOP of the enabled list
- [ ] Pressed F3+T to reload
- [ ] `/hexdebug testmodel` gives a sword
- [ ] `/hexdebug checkitem` shows `CustomModelData: 1`
- [ ] Frost Blade model displays correctly

## Still Not Working?

If you've followed all steps and it's still not working:

1. **Check server console** for errors when loading the resource pack
2. **Check Minecraft logs** (`.minecraft/logs/latest.log`) for texture loading errors
3. **Verify file paths** are exactly as shown (case-sensitive!)
4. **Test with a simple model** first (single cube) to isolate issues
5. **Compare with AltarSMP** resource pack structure

## Contact
If you're still stuck, provide:
- Output of `/hexdebug checkitem`
- Server console logs
- Minecraft `latest.log`
- Screenshots of the issue
