package test.indexedscope;
import java.util.*;
import net.vulkanmod.integration.opengl.GlCompatState;
import net.vulkanmod.integration.render.RenderStateSnapshot;
import net.vulkanmod.vulkan.DrawState;
import net.vulkanmod.vulkan.VRenderSystem;
import static org.lwjgl.opengl.GL11.*;
public final class IndexedScopeRegressionTest {
 private static int assertions;
 private static void check(boolean v,String m){assertions++;if(!v)throw new AssertionError(m);}
 private static void same(Object a,Object b,String m){check(a.equals(b),m+" expected="+a+" actual="+b);}
 private static GlCompatState state(){return VRenderSystem.getCompatState();}
 private static void pattern(int offset){
  for(int i=0;i<8;i++){state().setIndexedBlendEnabled(i,((i+offset)&1)==0);int m=(i*3+offset)&15;state().setIndexedColorMask(i,(m&1)!=0,(m&2)!=0,(m&4)!=0,(m&8)!=0);}
 }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

 public static void main(String[] args){
  state().reset();pattern(1);var outerColor=state().indexedColorState();var outer=DrawState.capture();
  pattern(4);var innerColor=state().indexedColorState();var inner=DrawState.capture();pattern(9);
  inner.restore();same(innerColor,state().indexedColorState(),"nested DrawState restores each attachment");
  check(VRenderSystem.legacyBlend==innerColor.blends().get(0)&&VRenderSystem.legacyMask==innerColor.masks().get(0),"restore uses semantic indexed backend synchronization");
  outer.restore();same(outerColor,state().indexedColorState(),"outer DrawState restores all eight asymmetrical slots");
  check(!outerColor.blends().get(0).equals(outerColor.blends().get(7))&&!outerColor.masks().get(0).equals(outerColor.masks().get(7)),"test exercises distinct 0 and 7");
  var old=new DrawState(false,GL_ONE,GL_ZERO,GL_ONE,GL_ZERO,true,GL_LESS,true,true,false,true,false,true,4,0x8006,0x8006);
  old.restore();for(int i=0;i<8;i++){check(!state().indexedBlendEnabled(i),"old DrawState scalar blend default "+i);check(state().indexedColorMask(i)==5,"old DrawState scalar mask default "+i);}
  pattern(2);var saved=RenderStateSnapshot.capture();var savedColor=state().indexedColorState();
  pattern(5);var nested=RenderStateSnapshot.capture();var nestedColor=state().indexedColorState();pattern(8);
  nested.restore();same(nestedColor,state().indexedColorState(),"nested full scope indexed restore");
  saved.restore();same(savedColor,state().indexedColorState(),"outer full scope indexed restore");same(saved.state(),RenderStateSnapshot.capture().state(),"full state roundtrip");
  var base=RenderStateSnapshot.State.builder().blendEnabled(false).colorMask(false,true,false,true).build();
  for(int i=0;i<8;i++){check(!base.indexedColorState().blends().get(i),"old builder broadcast blend "+i);check(base.indexedColorState().masks().get(i)==10,"old builder broadcast mask "+i);}
  var blends=new ArrayList<Boolean>(Collections.nCopies(8,false));var masks=new ArrayList<Integer>(Collections.nCopies(8,10));blends.set(7,true);masks.set(7,3);
  var payload=new GlCompatState.IndexedColorState(blends,masks);var builder=base.toBuilder().indexedColorState(payload);var explicit=builder.build();var snapshot=RenderStateSnapshot.capture(explicit);
  blends.set(7,false);masks.set(7,10);same(payload,explicit.indexedColorState(),"input lists cannot mutate captured payload");
  builder.indexedColorState(base.indexedColorState());same(payload,snapshot.state().indexedColorState(),"builder reuse cannot mutate snapshot");
  try{snapshot.state().indexedColorState().blends().set(7,false);throw new AssertionError("mutable blend escape");}catch(UnsupportedOperationException expected){assertions++;}
  try{outer.indexedColorState().masks().set(7,0);throw new AssertionError("mutable DrawState escape");}catch(UnsupportedOperationException expected){assertions++;}
  var copied=explicit.toBuilder().build();same(explicit,copied,"toBuilder preserves indexed value");check(explicit.hashCode()==copied.hashCode(),"equal indexed states hash equally");
  check(!base.equals(explicit),"slot7-only variation changes equality");check(base.hashCode()!=explicit.hashCode(),"slot7 variation included in hash");check(base.differences(explicit).contains("indexedColorState"),"indexed mismatch reported in differences");
  same(snapshot.state(),RenderStateSnapshot.capture(snapshot.state()).state(),"copy capture preserves indexed payload");
  RenderStateSnapshot.DeferredDrawModel pending=new RenderStateSnapshot.DeferredDrawModel();pending.begin(RenderStateSnapshot.DeferredKind.ITEM,base,explicit);pending.begin(RenderStateSnapshot.DeferredKind.ITEM,base,copied);check(pending.pendingCount()==2,"equal copied indexed deferred states batch");
  try{pending.begin(RenderStateSnapshot.DeferredKind.ITEM,base,base);throw new AssertionError("different indexed state batched");}catch(IllegalStateException expected){assertions++;}
  same(explicit,pending.prepareForFlush(base),"deferred flush preserves prepared indexed state");same(base,pending.finishFlush(),"deferred finish preserves caller indexed state");
  // Global overrides on a derived builder must broadcast the new values,
  // otherwise final indexed restore would silently undo the scalar change.
  pattern(1);var original=RenderStateSnapshot.capture().state();
  var blendOverride=original.toBuilder().blendEnabled(false).build();
  same(original.indexedColorState().masks(),blendOverride.indexedColorState().masks(),"derived blend override preserves independent masks");
  RenderStateSnapshot.capture(blendOverride).restore();
  for(int i=0;i<8;i++)check(!state().indexedBlendEnabled(i),"derived global blend disables index "+i);
  same(blendOverride,RenderStateSnapshot.capture().state(),"derived global blend roundtrip remains consistent");
  var maskOverride=original.toBuilder().colorMask(true,false,false,true).build();
  same(original.indexedColorState().blends(),maskOverride.indexedColorState().blends(),"derived mask override preserves independent blends");
  RenderStateSnapshot.capture(maskOverride).restore();
  for(int i=0;i<8;i++)check(state().indexedColorMask(i)==9,"derived global mask overrides index "+i);
  same(maskOverride,RenderStateSnapshot.capture().state(),"derived global mask roundtrip remains consistent");
  var both=original.toBuilder().blendEnabled(false).colorMask(false,true,true,false).build();
  RenderStateSnapshot.capture(both).restore();
  for(int i=0;i<8;i++)check(!state().indexedBlendEnabled(i)&&state().indexedColorMask(i)==6,"derived global overrides compose index "+i);
  same(both,RenderStateSnapshot.capture().state(),"composed derived overrides roundtrip");
  // Capture sets explicit indexed state after generic setters; the last explicit
  // payload must still win, without mutating previously captured snapshots.
  var restoredExplicit=original.toBuilder().blendEnabled(true).colorMask(true,true,true,true)
          .indexedColorState(original.indexedColorState()).build();
  same(original,restoredExplicit,"last explicit indexed state preserves asymmetry after global setters");
  RenderStateSnapshot.capture(restoredExplicit).restore();
  same(original,RenderStateSnapshot.capture().state(),"explicit override and real capture ordering preserve state");
  check(restoredExplicit.blendEnabled()==original.blendEnabled()&&restoredExplicit.colorMaskRed()==original.colorMaskRed()
          &&restoredExplicit.colorMaskGreen()==original.colorMaskGreen()&&restoredExplicit.colorMaskBlue()==original.colorMaskBlue()
          &&restoredExplicit.colorMaskAlpha()==original.colorMaskAlpha(),"last explicit payload synchronizes every scalar index-zero alias");
  var oppositeBlends=new ArrayList<Boolean>(original.indexedColorState().blends());oppositeBlends.set(0,true);
  var oppositeMasks=new ArrayList<Integer>(original.indexedColorState().masks());oppositeMasks.set(0,14);
  var oppositePayload=new GlCompatState.IndexedColorState(oppositeBlends,oppositeMasks);
  var explicitWins=original.toBuilder().blendEnabled(false).colorMask(true,false,false,false).indexedColorState(oppositePayload).build();
  check(explicitWins.blendEnabled()&&!explicitWins.colorMaskRed()&&explicitWins.colorMaskGreen()
          &&explicitWins.colorMaskBlue()&&explicitWins.colorMaskAlpha(),"explicit true/mask14 overrides preceding false/mask1 globals");
  RenderStateSnapshot.capture(explicitWins).restore();same(explicitWins,RenderStateSnapshot.capture().state(),"opposite explicit payload full state restore/recapture consistency");
  var nullPayload=original.toBuilder().blendEnabled(true).colorMask(false,false,true,false).indexedColorState(null).build();
  RenderStateSnapshot.capture(nullPayload).restore();same(nullPayload,RenderStateSnapshot.capture().state(),"null payload retains legacy scalar derivation");
  check(original.indexedColorState().blends().get(7)&&original.indexedColorState().masks().get(7)==6,"derived builders do not mutate original index7");
  check(state().errors().getAndClear()==GL_NO_ERROR,"real state recorded no unexpected errors");
  System.out.println("PASS real indexed scope semantics assertions="+assertions);
 }
}
