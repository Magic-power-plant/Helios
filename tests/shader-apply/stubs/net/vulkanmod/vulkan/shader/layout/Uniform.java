package net.vulkanmod.vulkan.shader.layout;
public class Uniform {
    public static class Info { public String name,type; public int size; }
    private final Info info=new Info();
    public java.util.function.Supplier<net.vulkanmod.vulkan.util.MappedBuffer> supplier;
    public Uniform() { this("", ""); }
    public Uniform(String name,String type) { info.name=name;info.type=type; }
    public String getName() { return info.name; }
    public Info getInfo() { return info; }
    public void setSupplier(java.util.function.Supplier<net.vulkanmod.vulkan.util.MappedBuffer> supplier) { this.supplier=supplier; }
}
