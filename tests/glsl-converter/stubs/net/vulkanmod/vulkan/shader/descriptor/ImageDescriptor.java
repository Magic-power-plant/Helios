package net.vulkanmod.vulkan.shader.descriptor;
public final class ImageDescriptor {
 public final String qualifier,name;public final int imageIdx;private final int binding;private final boolean storageImage;
 public ImageDescriptor(int b,String q,String n,int i){this(b,q,n,i,false);}
 public ImageDescriptor(int b,String q,String n,int i,boolean storageImage){binding=b;qualifier=q;name=n;imageIdx=i;this.storageImage=storageImage;}
 public int getBinding(){return binding;}public boolean isStorageImage(){return storageImage;}
}
