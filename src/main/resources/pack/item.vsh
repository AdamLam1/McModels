#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:light.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
#ifdef GLINT_SPECIAL
layout(location = 5) in vec2 UV3;
#endif
layout(location = 6) in vec3 Normal;

#ifndef OIT_ALPHA_ONLY
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
#endif
layout(location = 2) out vec4 vertexColor;
#ifndef OIT_ALPHA_ONLY
layout(location = 3) out vec4 lightMapColor;
layout(location = 4) out vec4 overlayColor;
#endif

layout(location = 5) out vec2 texCoord0;
#ifdef GLINT
layout(location = 6) out vec2 texCoordGlint;
#endif
// McModels: 1.0 dla wlasnej kopii modelu gracza (zabarwienie 254, 255, 253), 0.0 dla pozostalych.
layout(location = 7) flat out float mcOwnCopy;
// McModels: odleglosc wierzcholka od kamery (w przestrzeni widoku).
layout(location = 8) out float mcCamDist;

void main() {
    vec4 color = Color;
    mcOwnCopy = 0.0;
    mcCamDist = 0.0;

    // McModels: wlasna kopia modelu gracza ma stale zabarwienie rgb(254, 255, 253) (prawie biale -
    // shadery typu Iris pomijaja ten plik i wtedy kopia nie wyglada na zabarwiona).
    // W pierwszej osobie kamera znajduje sie tuz przy modelu - shader ja ukrywa,
    // a w trzeciej osobie (F5) kamera jest kilka blokow dalej i model jest widoczny.
    ivec3 code = ivec3(round(Color.rgb * 255.0));
    if (code.r == 254 && code.g == 255 && code.b == 253) {
        vec3 viewPos = (ModelViewMat * vec4(Position, 1.0)).xyz;
        mcOwnCopy = 1.0;
        mcCamDist = length(viewPos);
        color = vec4(1.0, 1.0, 1.0, Color.a);
    }

    // McModels: skorzana zbroja we wlasnej kopii zachowuje kolor farby, a znacznik ma w dolnych 4 bitach skladowych.
    if ((code.r & 15) == 13 && (code.g & 15) == 6 && (code.b & 15) == 11) {
        mcOwnCopy = 1.0;
        mcCamDist = length((ModelViewMat * vec4(Position, 1.0)).xyz);
    }

    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    #ifndef OIT_ALPHA_ONLY
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    #endif
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, color);
    #ifndef OIT_ALPHA_ONLY
    lightMapColor = sample_lightmap(Sampler2, UV2);
    overlayColor = texelFetch(Sampler1, UV1, 0);
    #endif

    texCoord0 = UV0;
    #ifdef GLINT
    #ifdef GLINT_SPECIAL
    texCoordGlint = (TextureMat * vec4(UV3, 0.0, 1.0)).xy;
    #else
    texCoordGlint = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;
    #endif
    #endif
}
