#version 150

#moj_import <fog.glsl>

uniform sampler2D Sampler0;
uniform sampler2D Sampler3;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform float BloodFac;

in float vertexDistance;
in vec4 vertexColor;
in vec4 lightMapColor;
in vec4 overlayColor;
in vec2 texCoord0;

out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    vec4 bloodColor = texture(Sampler3, texCoord0 * textureSize(Sampler0, 0) / textureSize(Sampler3, 0));

    if (color.a < 0.1) {
        discard;
    }

    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
    color.rgb = mix(color.rgb, bloodColor.rgb, bloodColor.a * 0.5 * BloodFac);

    // 只乘 RGB，绝不动 alpha。原版实体 shader 写成 `color *= lightMapColor` 会把 alpha 也乘上
    // 光照图；一旦尸体绘制时光照图(Sampler2)因故没绑上，lightMapColor.a=0 → color.a<0.1 →
    // 整具被 discard 静默丢弃（几何体/着色器全正常却看不到）。这里保住纹理 alpha，光照缺失时
    // 顶多偏暗，绝不会整具消失。
    color.rgb *= max(lightMapColor.rgb, vec3(0.15));
    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
}