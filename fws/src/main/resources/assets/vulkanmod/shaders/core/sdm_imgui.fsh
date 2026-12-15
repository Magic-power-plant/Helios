#version 150
uniform sampler2D DiffuseSampler;
in vec2 texCoord;
in vec4 vertexColor;
out vec4 fragColor;
void main() {
    fragColor = vertexColor * texture(DiffuseSampler, texCoord);
}
