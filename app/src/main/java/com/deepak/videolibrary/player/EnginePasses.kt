package com.deepak.videolibrary.player

import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.UnstableApi

/**
 * The smoothing's two passes on the graphics chip: the film's picture into the engine's YUV picture, and the engine's
 * finished picture back into colours. They stand here with the sizes they are given, so that a test can run exactly
 * what the effect runs. The engine's picture is the film with a margin on every side ([EngineMargin]).
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal object EnginePasses {
    /** The read-back of the engine's picture is packed: four of its bytes in every point that is read. */
    fun packedWidth(engineWidth: Int): Int = (engineWidth + 3) / 4

    fun packedHeight(engineWidth: Int, engineHeight: Int): Int {
        val row = packedWidth(engineWidth) * 4
        return (engineWidth * engineHeight * 3 / 2 + row - 1) / row
    }

    /** The film's picture (`uRgb`), [width] by [height], into the engine's YUV picture with its [margin], packed. */
    fun intoYuv(hdr: Boolean, width: Int, height: Int, margin: Int): GlProgram {
        val engineWidth = width + 2 * margin
        val engineHeight = height + 2 * margin
        return GlProgram(
            "attribute vec2 aPosition; void main(){gl_Position=vec4(aPosition,0.,1.);}",
            "precision highp float; uniform sampler2D uRgb; uniform vec2 uSize; uniform vec2 uFilm; uniform float uMargin; uniform float uPackedWidth;" +
                // A point of the engine's picture reads the film a margin further in; outside the film its edge is held.
                "vec2 at(vec2 p){return clamp((p-uMargin)/uFilm,.5/uFilm,1.-.5/uFilm);}" +
                // SDR: the picture's own colours, limited-range BT.709 YUV. HDR: linear light PQ-encoded first,
                // then full-range BT.2020 YUV, so all 256 steps go to the picture.
                (if (hdr) HDR_PQ_OETF + "vec3 px(vec2 uv){return pqOetf(texture2D(uRgb,uv).rgb);}" +
                    "const vec3 KY=vec3(.2627,.6780,.0593); const float KB=1.8814; const float KR=1.4746;" +
                    "const float Y0=0.; const float YS=255.; const float CS=255.;"
                else "vec3 px(vec2 uv){return texture2D(uRgb,uv).rgb;}" +
                    "const vec3 KY=vec3(.2126,.7152,.0722); const float KB=1.8556; const float KR=1.5748;" +
                    "const float Y0=16.; const float YS=219.; const float CS=224.;") +
                "float valueAt(float i){float area=uSize.x*uSize.y; if(i>=area*1.5)return 0.;" +
                "if(i<area){vec2 xy=vec2(mod(i,uSize.x),floor(i/uSize.x));" +
                "vec3 c=px(at(xy+.5));return (Y0+YS*dot(c,KY))/255.;}" +
                "float j=mod(i-area,area*.25);vec2 xy=vec2(mod(j,uSize.x*.5),floor(j/(uSize.x*.5)))*2.;" +
                "vec3 c=(px(at(xy+vec2(.5,.5)))+px(at(xy+vec2(1.5,.5)))+" +
                "px(at(xy+vec2(.5,1.5)))+px(at(xy+vec2(1.5,1.5))))*.25;" +
                "float y=dot(c,KY);float uv=i<area*1.25?(c.b-y)/KB:(c.r-y)/KR;" +
                "return clamp((128.+CS*uv)/255.,0.,1.);}" +
                "void main(){float i=(floor(gl_FragCoord.y)*uPackedWidth+floor(gl_FragCoord.x))*4.;" +
                "gl_FragColor=vec4(valueAt(i),valueAt(i+1.),valueAt(i+2.),valueAt(i+3.));}"
        ).apply {
            setBufferAttribute("aPosition", floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f), 2)
            setFloatsUniform("uSize", floatArrayOf(engineWidth.toFloat(), engineHeight.toFloat()))
            setFloatsUniform("uFilm", floatArrayOf(width.toFloat(), height.toFloat()))
            setFloatUniform("uMargin", margin.toFloat())
            setFloatUniform("uPackedWidth", packedWidth(engineWidth).toFloat())
        }
    }

    /**
     * The engine's finished picture (`uY`, `uU`, `uV`) into colours: the film's own part of it, [width] by [height],
     * inside the [margin]. [sharp] when it is drawn larger than the film is worked in.
     */
    fun outOfYuv(hdr: Boolean, sharp: Boolean, width: Int, height: Int, margin: Int): GlProgram {
        val engineWidth = width + 2 * margin
        val engineHeight = height + 2 * margin
        // Catmull-Rom bicubic (nine texture reads) for the picture detail; colour is soft enough for plain filtering.
        val sharpLuma = "uniform vec2 uYSize; float lumaAt(vec2 uv){" +
            "vec2 sp=uv*uYSize; vec2 t1=floor(sp-.5)+.5; vec2 f=sp-t1;" +
            "vec2 w0=f*(-.5+f*(1.-.5*f)); vec2 w1=1.+f*f*(-2.5+1.5*f); vec2 w2=f*(.5+f*(2.-1.5*f)); vec2 w3=f*f*(-.5+.5*f);" +
            "vec2 w12=w1+w2; vec2 o12=w2/w12;" +
            "vec2 a=(t1-1.)/uYSize; vec2 b=(t1+o12)/uYSize; vec2 c=(t1+2.)/uYSize;" +
            "float r=texture2D(uY,vec2(a.x,a.y)).r*w0.x*w0.y+texture2D(uY,vec2(b.x,a.y)).r*w12.x*w0.y+texture2D(uY,vec2(c.x,a.y)).r*w3.x*w0.y" +
            "+texture2D(uY,vec2(a.x,b.y)).r*w0.x*w12.y+texture2D(uY,vec2(b.x,b.y)).r*w12.x*w12.y+texture2D(uY,vec2(c.x,b.y)).r*w3.x*w12.y" +
            "+texture2D(uY,vec2(a.x,c.y)).r*w0.x*w3.y+texture2D(uY,vec2(b.x,c.y)).r*w12.x*w3.y+texture2D(uY,vec2(c.x,c.y)).r*w3.x*w3.y;" +
            "return r;} "
        val lumaRead = if (sharp) "lumaAt(vTex)" else "texture2D(uY,vTex).r"
        return GlProgram(
            // What is shown is read from inside the margin: the film's own part of the engine's picture.
            "attribute vec2 aPosition; varying vec2 vTex; uniform vec2 uFilm; uniform vec2 uEngine; uniform float uMargin;" +
                "void main(){gl_Position=vec4(aPosition,0.,1.);vTex=(uMargin+(aPosition*.5+.5)*uFilm)/uEngine;}",
            "precision highp float; varying vec2 vTex; uniform sampler2D uY; uniform sampler2D uU; uniform sampler2D uV; " +
                (if (sharp) sharpLuma else "") +
                (if (hdr) {
                    // Back from the engine's PQ-encoded full-range BT.2020 YUV to linear light for Media3.
                    HDR_PQ_EOTF +
                        "void main(){float y=" + lumaRead + ";" +
                        "float u=texture2D(uU,vTex).r-128./255.;" +
                        "float v=texture2D(uV,vTex).r-128./255.;" +
                        "vec3 pq=clamp(vec3(y+1.4746*v,y-.164553*u-.571353*v,y+1.8814*u),0.,1.);" +
                        "gl_FragColor=vec4(pqEotf(pq),1.);}"
                } else {
                    "void main(){float y=((" + lumaRead + ")-16./255.)*(255./219.);" +
                        "float u=(texture2D(uU,vTex).r-128./255.)*(255./224.);" +
                        "float v=(texture2D(uV,vTex).r-128./255.)*(255./224.);" +
                        "gl_FragColor=vec4(y+1.5748*v,y-.187324*u-.468124*v,y+1.8556*u,1.);}"
                }),
        ).apply {
            setBufferAttribute("aPosition", floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f), 2)
            setFloatsUniform("uFilm", floatArrayOf(width.toFloat(), height.toFloat()))
            setFloatsUniform("uEngine", floatArrayOf(engineWidth.toFloat(), engineHeight.toFloat()))
            setFloatUniform("uMargin", margin.toFloat())
            if (sharp) setFloatsUniform("uYSize", floatArrayOf(engineWidth.toFloat(), engineHeight.toFloat()))
        }
    }
}

/** BT.2100 PQ: linear light (1.0 = 10,000 nits) to the PQ curve, and back. GLSL ES 2 snippets. */
private const val HDR_PQ_OETF =
    "vec3 pqOetf(vec3 l){const float m1=2610./16384.;const float m2=2523./4096.*128.;const float c1=3424./4096.;" +
        "const float c2=2413./4096.*32.;const float c3=2392./4096.*32.;" +
        "vec3 p=pow(clamp(l,0.,1.),vec3(m1));return pow((c1+c2*p)/(1.+c3*p),vec3(m2));}"
private const val HDR_PQ_EOTF =
    "vec3 pqEotf(vec3 e){const float m1=2610./16384.;const float m2=2523./4096.*128.;const float c1=3424./4096.;" +
        "const float c2=2413./4096.*32.;const float c3=2392./4096.*32.;" +
        "vec3 t=pow(clamp(e,0.,1.),vec3(1./m2));t=max(t-c1,0.)/(c2-c3*t);return pow(t,vec3(1./m1));}"
