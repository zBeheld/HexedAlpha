HexedAlpha Resource Pack Setup Instructions
===========================================

This resource pack structure has been created for you. You need to replace the placeholder files with your actual model and textures from Blockbench.

CURRENT STRUCTURE:
HexedAlphaTextures/
├── pack.mcmeta (✓ Created)
└── assets/
    └── minecraft/
        ├── models/
        │   └── item/
        │       ├── diamond_sword.json (✓ Created - with custom model override)
        │       └── frost_blade.json (⚠ Placeholder - needs replacement)
        └── textures/
            └── item/
                └── frost_blade.png (⚠ Placeholder - needs replacement)

STEPS TO COMPLETE:
==================

1. REPLACE THE MODEL FILE:
   - Open Blockbench with your Frost Sword model
   - Go to File > Export > Export Block/Item Model
   - Save as: frost_blade.json
   - Replace the file at:
     HexedAlphaTextures\assets\minecraft\models\item\frost_blade.json

2. REPLACE THE TEXTURE FILE:
   - Export your texture from Blockbench or use your FrostSwordHandleTexture.png
   - Rename it to: frost_blade.png
   - Replace the file at:
     HexedAlphaTextures\assets\minecraft\textures\item\frost_blade.png

3. ZIP THE RESOURCE PACK:
   - Select ALL files and folders INSIDE HexedAlphaTextures (not the folder itself)
   - Right-click > Send to > Compressed (zipped) folder
   - Rename the zip to: HexedAlphaTextures.zip

4. INSTALL IN MINECRAFT:
   - Copy HexedAlphaTextures.zip to your Minecraft resourcepacks folder:
     %appdata%\.minecraft\resourcepacks\
   - In Minecraft: Options > Resource Packs > Enable HexedAlphaTextures

5. TEST IN-GAME:
   - Use /getfrosthex to get an Ice Hex
   - Combine any sword with Ice Hex in an anvil
   - The custom 3D model should appear!

IMPORTANT NOTES:
- The plugin code is already configured to use custom_model_data: 1
- When you combine a sword with Ice Hex in an anvil, it automatically applies the custom model
- If textures don't show up, try reloading the resource pack in-game (F3+T)
- Make sure your Blockbench model exports in Java Edition format
