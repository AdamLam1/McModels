package pl.mcmodels.catalog;

import org.bukkit.profile.PlayerTextures;

/**
 * Buduje geometrie postaci (klasyczny gracz 8x32x4 px) z tekstury skorki 64x64.
 * Skorki 2D sa renderowane tym samym mechanizmem co modele 3D (encje ItemDisplay
 * + paczka zasobow), dzieki czemu klient Minecrafta nie musi pobierac tekstur
 * z zewnetrznych serwerow.
 */
public final class PlayerSkinModel {
    private PlayerSkinModel() {}

    public static ModelSpec build(byte[] png, PlayerTextures.SkinModel model) {
        boolean slim = model == PlayerTextures.SkinModel.SLIM;
        ModelSpec spec = new ModelSpec();
        spec.name = "Postac";
        spec.scale = 1f;

        ModelSpec.Texture tex = new ModelSpec.Texture();
        tex.name = "skin.png";
        tex.width = 64;
        tex.height = 64;
        tex.png = png;
        spec.textures.add(tex);

        // Uklad czesci jak w modelu gracza Minecrafta: czesci sa niezalezne (bez rodzica), osie obrotu
        // w tych samych miejscach co w grze (szyja, barki, biodra) - animacje odpowiadaja grze.
        // glowa 8x8x8 (UV 0,0) - obraca sie wokol szyi
        ModelSpec.Part head = part("head", null, "head", 0f, 24f, 0f);
        head.cubes.add(box(0, 0, -4f, 24f, -4f, 4f, 32f, 4f));

        // tulow 8x12x4 (UV 16,16), os obrotu przy szyi
        ModelSpec.Part body = part("body", null, "body", 0f, 24f, 0f);
        body.cubes.add(box(16, 16, -4f, 12f, -2f, 4f, 24f, 2f));

        // prawa reka (+X) 4x12x4 klasyczna lub 3x12x4 slim (UV 40,16), os obrotu w barku
        float armW = slim ? 3f : 4f;
        ModelSpec.Part armRight = part("arm_right", null, "arm_right", 5f, 22f, 0f);
        armRight.cubes.add(box(40, 16, 4f, 12f, -2f, 4f + armW, 24f, 2f));

        // lewa reka (-X) (UV 32,48)
        ModelSpec.Part armLeft = part("arm_left", null, "arm_left", -5f, 22f, 0f);
        armLeft.cubes.add(box(32, 48, -4f - armW, 12f, -2f, -4f, 24f, 2f));

        // prawa noga (+X) (UV 0,16)
        ModelSpec.Part legRight = part("leg_right", null, "leg_right", 1.9f, 12f, 0f);
        legRight.cubes.add(box(0, 16, 0f, 0f, -2f, 4f, 12f, 2f));

        // lewa noga (-X) (UV 16,48)
        ModelSpec.Part legLeft = part("leg_left", null, "leg_left", -1.9f, 12f, 0f);
        legLeft.cubes.add(box(16, 48, -4f, 0f, -2f, 0f, 12f, 2f));

        spec.parts.add(body);
        spec.parts.add(head);
        spec.parts.add(armRight);
        spec.parts.add(armLeft);
        spec.parts.add(legRight);
        spec.parts.add(legLeft);
        return spec;
    }

    private static ModelSpec.Part part(String name, String parent, String role, float px, float py, float pz) {
        ModelSpec.Part p = new ModelSpec.Part();
        p.name = name;
        p.parent = parent;
        p.role = role;
        p.pivot = new float[]{px, py, pz};
        return p;
    }

    private static ModelSpec.Cube box(float u, float v, float x1, float y1, float z1, float x2, float y2, float z2) {
        ModelSpec.Cube c = new ModelSpec.Cube();
        c.from = new float[]{x1, y1, z1};
        c.to = new float[]{x2, y2, z2};
        ModelSpec.applyBoxUv(c, 0, u, v);
        return c;
    }
}
