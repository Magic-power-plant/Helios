package com.mojang.blaze3d.vertex; public class VertexFormat {
 public java.util.List<String> getElementAttributeNames(){return java.util.List.of("Position");}
 public java.util.List<VertexFormatElement> getElements(){return java.util.List.of(new VertexFormatElement(VertexFormatElement.Usage.POSITION));}
 public int getVertexSize(){return 16;} public enum Mode { TRIANGLES(4), LINES(1), LINE_STRIP(3); public final int asGLMode; Mode(int gl){asGLMode=gl;} } public enum IndexType { SHORT, INT } }
