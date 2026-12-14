package test.glredirect;

import net.vulkanmod.integration.opengl.GlCompatState;
import net.vulkanmod.integration.opengl.GlSmallState;
import net.vulkanmod.integration.opengl.GlDrawStateVersion;
import java.util.List;
import static org.lwjgl.opengl.GL33C.*;

/** Real indexed context state: no FBO/VAO/renderer implementation is substituted here. */
public final class IndexedColorStateRegressionTest {
    private static int assertions;
    private static void check(boolean value,String message){assertions++;if(!value)throw new AssertionError(message);}
    private static void error(GlCompatState state,int value){check(state.errors().getAndClear()==value,"GL error "+value);}
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        var state=new GlCompatState();
        for(int i=0;i<8;i++){check(state.indexedBlendEnabled(i),"existing MC blend default retained");check(state.indexedColorMask(i)==15,"default full mask");}
        state.disable(GL_BLEND);
        for(int i=0;i<8;i++)check(!state.indexedBlendEnabled(i),"global blend disable updates all indices");
        check(state.setIndexedCapability(GL_BLEND,7,true),"index seven enable");
        check(state.isEnabledIndexed(GL_BLEND,7)&&!state.isEnabled(GL_BLEND),"index seven independent from legacy index zero");
        check(state.setIndexedCapability(GL_BLEND,0,true)&&state.blendEnabled(),"index zero legacy query alias");
        state.setColorMask(false,true,false,true);
        for(int i=0;i<8;i++)check(state.indexedColorMask(i)==10,"global color mask updates all indices");
        check(state.setIndexedColorMask(3,true,false,false,true),"set index three mask");
        check(state.indexedColorMask(3)==9&&state.indexedColorMask(0)==10,"mask isolation");
        state.setIndexedColorMask(0,true,false,true,false);
        check(state.colorMaskRed()&&!state.colorMaskGreen()&&state.colorMaskBlue()&&!state.colorMaskAlpha(),"index zero scalar mask aliases");
        var saved=state.indexedColorState();
        state.bindDrawFramebuffer(17);state.bindReadFramebuffer(21);state.bindVertexArray(2);
        check(saved.equals(state.indexedColorState()),"indexed blend/mask belongs to context, not FBO or VAO");
        state.enable(GL_BLEND);state.setColorMask(true,true,true,true);
        check(!saved.equals(state.indexedColorState()),"global override changes snapshot");
        var inner=state.indexedColorState();
        state.setIndexedColorMask(7,false,false,false,false);state.setIndexedBlendEnabled(3,false);
        state.restoreIndexedColorState(inner);
        check(inner.equals(state.indexedColorState()),"nested inner restore preserves all indices");
        state.restoreIndexedColorState(saved);
        check(saved.equals(state.indexedColorState()),"outer restore recovers asymmetric indexed values");
        check(state.blendEnabled()==saved.blends().get(0)&&state.indexedColorMask(0)==saved.masks().get(0),"scope restore preserves legacy index zero aliases");
        try{saved.masks().set(0,0);throw new AssertionError("mutable masks");}catch(UnsupportedOperationException expected){check(true,"immutable mask list");}
        try{saved.blends().set(0,false);throw new AssertionError("mutable blends");}catch(UnsupportedOperationException expected){check(true,"immutable blend list");}
        for(int invalid:new int[]{-1,8,Integer.MAX_VALUE}){
            check(!state.setIndexedBlendEnabled(invalid,true),"bad blend index rejected");error(state,GL_INVALID_VALUE);
            check(!state.setIndexedColorMask(invalid,true,true,true,true),"bad mask index rejected");error(state,GL_INVALID_VALUE);
            check(saved.equals(state.indexedColorState()),"failed setters preserve every index");
        }
        check(!state.setIndexedCapability(GL_DEPTH_TEST,0,true),"unsupported indexed cap");error(state,GL_INVALID_ENUM);
        check(!state.isEnabledIndexed(GL_DEPTH_TEST,0),"unknown indexed query cap");error(state,GL_INVALID_ENUM);
        check(!state.isEnabledIndexed(GL_BLEND,8),"query index checked");error(state,GL_INVALID_VALUE);
        check(saved.equals(state.indexedColorState()),"failed queries preserve state");
        var independent=new GlCompatState();independent.disable(GL_BLEND);independent.setColorMask(false,false,false,false);
        check(saved.equals(state.indexedColorState()),"context isolation");
        state.reset();
        for(int i=0;i<8;i++){check(state.indexedBlendEnabled(i),"reset blend defaults");check(state.indexedColorMask(i)==15,"reset mask defaults");}
        check(!saved.equals(state.indexedColorState()),"reset does not mutate old immutable snapshot");
        error(state,GL_NO_ERROR);
        state.configureDrawBufferLimit(4);
        check(state.maxDrawBuffers()==4,"reported implementation limit follows configured device capacity");
        check(!state.setIndexedColorMask(4,true,true,true,true),"index beyond actual device capacity rejected");error(state,GL_INVALID_VALUE);
        check(!state.setIndexedBlendEnabled(7,true),"eight stored slots do not imply eight supported outputs");error(state,GL_INVALID_VALUE);
        state.reset();check(state.maxDrawBuffers()==4,"context reset retains implementation limit");
        state.configureDrawBufferLimit(8);check(state.setIndexedBlendEnabled(7,false),"restoring implementation capacity permits last index");
        drawVersionAndTextureUnits();
        System.out.println("PASS real indexed blend/color context state assertions="+assertions);
    }

    /** Real context/store callbacks, not a copied revision model. No renderer or GPU is initialized. */
    private static void drawVersionAndTextureUnits(){
        var state=new GlCompatState();
        check(GlCompatState.MAX_TEXTURE_UNITS==48,"combined texture state really has 48 units");
        check(state.samplers().unitCount()==48,"sampler binding storage agrees with combined texture state");
        long version=state.drawStateVersion();
        state.blendEnabled();state.depthRange();state.blendColor();state.indexedBlendEnabled(0);
        state.indexedColorMask(0);state.indexedColorState();state.smallState().capture();state.samplers().binding(0);
        state.textureBinding(47,GL_TEXTURE_2D);state.vertexAttributes().floatValue(0,0);
        check(state.drawStateVersion()==version,"pure getters and immutable captures do not invalidate a prepared draw");

        state.setIndexedColorMask(2,false,true,false,true);
        check(state.drawStateVersion()>version,"indexed mask mutation invalidates prepared pipeline state");
        version=state.drawStateVersion();
        state.setIndexedColorMask(2,false,true,false,true);
        check(state.drawStateVersion()==version,"same indexed mask leaves revision stable");
        state.setIndexedBlendEnabled(2,false);
        check(state.drawStateVersion()>version,"indexed blend mutation invalidates prepared pipeline state");
        var indexed=state.indexedColorState();
        version=state.drawStateVersion();state.restoreIndexedColorState(indexed);
        check(state.drawStateVersion()>version,"trusted indexed restore always invalidates even when values match");
        version=state.drawStateVersion();
        check(!state.setIndexedColorMask(48,true,true,true,true),"invalid indexed mutation rejected");
        error(state,GL_INVALID_VALUE);
        check(state.drawStateVersion()==version,"failed indexed mutation and error read do not alter draw revision");

        int sampler=state.samplers().gen();
        version=state.drawStateVersion();
        state.samplers().bind(47,sampler);
        check(state.samplers().binding(47)==sampler&&state.drawStateVersion()>version,"sampler unit 47 bind triggers context callback");
        version=state.drawStateVersion();state.samplers().bind(47,sampler);
        check(state.drawStateVersion()==version,"same sampler binding does not invalidate");
        state.samplers().parameteri(sampler,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        check(state.drawStateVersion()>version,"direct sampler scalar parameter mutation reaches context revision");
        version=state.drawStateVersion();state.samplers().parameteri(sampler,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        check(state.drawStateVersion()==version,"same sampler parameters leave revision stable");
        state.samplers().parameterfv(sampler,GL_TEXTURE_BORDER_COLOR,new float[]{.25f,.5f,.75f,1});
        check(state.drawStateVersion()>version,"direct sampler vector parameter mutation reaches context revision");
        version=state.drawStateVersion();state.samplers().parameters(sampler);
        check(state.drawStateVersion()==version,"sampler parameter read does not invalidate");
        state.samplers().bind(48,sampler);error(state,GL_INVALID_VALUE);
        check(state.samplers().binding(47)==sampler&&state.drawStateVersion()==version,"unit 48 sampler bind rejected without mutation");
        state.samplers().delete(sampler);
        check(state.samplers().binding(47)==0&&state.drawStateVersion()>version,"sampler deletion unbinds last unit and invalidates");
        version=state.drawStateVersion();state.samplers().delete(sampler);
        check(state.drawStateVersion()==version,"deleting an absent sampler leaves revision stable");

        state.activeTexture(GL_TEXTURE0+47);
        check(state.activeTexture()==GL_TEXTURE0+47,"texture unit 47 is selectable");
        version=state.drawStateVersion();state.bindTexture(GL_TEXTURE_2D,91);
        check(state.textureBinding(47,GL_TEXTURE_2D)==91&&state.drawStateVersion()>version,"last texture binding storage is real and versioned");
        version=state.drawStateVersion();state.bindTexture(GL_TEXTURE_2D,91);
        check(state.drawStateVersion()==version,"same texture name and target leave version stable");
        state.bindTexture(GL_TEXTURE_2D_ARRAY,92);
        check(state.textureBinding(47,GL_TEXTURE_2D_ARRAY)==92&&state.textureBinding(47,GL_TEXTURE_2D)==91,"unit 47 target bindings are independent");
        version=state.drawStateVersion();state.activeTexture(GL_TEXTURE0+48);error(state,GL_INVALID_ENUM);
        check(state.activeTexture()==GL_TEXTURE0+47&&state.drawStateVersion()==version,"unit 48 texture selector rejected without mutation");
        state.deleteTextureBindings(91);
        check(state.textureBinding(47,GL_TEXTURE_2D)==0&&state.drawStateVersion()>version,"deletion clears and invalidates unit 47 texture binding");

        version=state.drawStateVersion();state.smallState().setBlendColor(.2f,.4f,.6f,.8f);
        check(state.drawStateVersion()>version,"direct small-state mutation reaches context revision");
        version=state.drawStateVersion();state.smallState().setBlendColor(.2f,.4f,.6f,.8f);
        check(state.drawStateVersion()==version,"repeated small-state assignment leaves version stable");
        state.smallState().setSampleMask(1,0x80000001);
        check(state.drawStateVersion()>version,"high sample-mask word callback invalidates");
        version=state.drawStateVersion();state.smallState().setCapability(GlSmallState.SAMPLE_MASK,true);
        check(state.drawStateVersion()>version,"sample mask enable callback invalidates");
        version=state.drawStateVersion();state.smallState().setCapability(GlSmallState.PRIMITIVE_RESTART,true);
        check(state.primitiveRestartEnabled()&&state.drawStateVersion()>version,"restart enable callback invalidates");
        version=state.drawStateVersion();state.smallState().setPrimitiveRestartIndex(0xFFFFFFFF);
        check(state.primitiveRestartIndex()==-1&&state.drawStateVersion()>version,"raw uint restart sentinel callback invalidates");
        var small=state.smallState().capture();
        version=state.drawStateVersion();state.smallState().setDepthRange(.75,.25);
        check(state.drawStateVersion()>version,"depth-range callback invalidates");
        version=state.drawStateVersion();state.smallState().restore(small);
        check(state.smallState().capture().equals(small)&&state.drawStateVersion()>version,"scope restore restores values but never an old version");
        version=state.drawStateVersion();state.smallState().restore(small);
        check(state.drawStateVersion()>version,"same-value full small-state restore still invalidates");

        version=state.drawStateVersion();state.vertexAttributes().set(0,.25,.5,.75,1);
        check(state.drawStateVersion()>version,"direct current-attribute assignment reaches context revision");
        version=state.drawStateVersion();state.vertexAttributes().reset();
        check(state.drawStateVersion()>version,"current-attribute reset reaches context revision");
        version=state.drawStateVersion();GlDrawStateVersion.resourceChanged();
        check(state.drawStateVersion()>version,"global shared-resource generation participates in context version without allocation");
        version=state.drawStateVersion();state.markDrawStateChanged();
        check(state.drawStateVersion()>version,"explicit external-store invalidation hook is monotonic");
        version=state.drawStateVersion();state.invalidateDrawState();
        check(state.drawStateVersion()>version,"compatibility invalidation alias is monotonic");
        version=state.drawStateVersion();state.reset();
        check(state.drawStateVersion()>version,"full context reset never resets the draw generation");
        check(state.samplers().unitCount()==48&&state.textureBinding(47,GL_TEXTURE_2D)==0,"context reset retains real 48-unit storage");
        error(state,GL_NO_ERROR);
    }
}
