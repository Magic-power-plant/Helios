package net.minecraft.resources;
public record ResourceLocation(String namespace,String path) {
 public String getNamespace(){return namespace;} public String getPath(){return path;}
 public static ResourceLocation tryParse(String s){int i=s.indexOf(':');return i<0?tryBuild("minecraft",s):tryBuild(s.substring(0,i),s.substring(i+1));}
 public static ResourceLocation tryBuild(String n,String p){return n.matches("[a-z0-9_.-]+")&&p.matches("[a-zA-Z0-9_./*-]+")?new ResourceLocation(n,p):null;}
 public static ResourceLocation fromNamespaceAndPath(String n,String p){return new ResourceLocation(n,p);}
 public static ResourceLocation parse(String s){return tryParse(s);}
 public String toString(){return namespace+":"+path;}
}
