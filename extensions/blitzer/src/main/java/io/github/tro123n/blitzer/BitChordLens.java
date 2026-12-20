package io.github.tro123n.blitzer;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

// SPDX-License-Identifier: Apache-2.0
// Copyright 2025 Kyant
// From Kyant0/backdrop 2.0.0 as shipped by BitChord 7fea3d11, Shaders.kt
// (RoundedRectSDF and RoundedRectRefractionWithDispersionShaderString).
// See licenses/backdrop-Apache-2.0.txt. Changes: clip to the moving pill
// inside a larger Maps strip, guard zero vectors and keep premultiplied alpha.
// The uniforms correspond to BitChord's Lens.kt and LiquidGlass.kt.
final class BitChordLens {
    static final String PROGRAM =
            "uniform shader content;\n" +
            "\n" +
            "uniform float2 size;\n" +
            "uniform float2 offset;\n" +
            "uniform float4 cornerRadii;\n" +
            "uniform float refractionHeight;\n" +
            "uniform float refractionAmount;\n" +
            "uniform float depthEffect;\n" +
            "uniform float chromaticAberration;\n" +
            "\n" +
            "\n" +
            "float radiusAt(float2 coord, float4 radii) {\n" +
            "    if (coord.x >= 0.0) {\n" +
            "        if (coord.y <= 0.0) return radii.y;\n" +
            "        else return radii.z;\n" +
            "    } else {\n" +
            "        if (coord.y <= 0.0) return radii.x;\n" +
            "        else return radii.w;\n" +
            "    }\n" +
            "}\n" +
            "\n" +
            "float sdRoundedRect(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n" +
            "    float outside = length(max(cornerCoord, 0.0)) - radius;\n" +
            "    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);\n" +
            "    return outside + inside;\n" +
            "}\n" +
            "\n" +
            "float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n" +
            "    if (cornerCoord.x > 0.0 || cornerCoord.y > 0.0) {\n" +
            "        return sign(coord) * normalize(max(cornerCoord, 0.0));\n" +
            "    } else {\n" +
            "        float gradX = step(cornerCoord.y, cornerCoord.x);\n" +
            "        return sign(coord) * float2(gradX, 1.0 - gradX);\n" +
            "    }\n" +
            "}\n" +
            "\n" +
            "float circleMap(float x) {\n" +
            "    return 1.0 - sqrt(1.0 - x * x);\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 coord) {\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float2 centeredCoord = (coord + offset) - halfSize;\n" +
            "    float radius = radiusAt(coord, cornerRadii);\n" +
            "\n" +
            "    float sd = sdRoundedRect(centeredCoord, halfSize, radius);\n" +
            "    if (sd > 0.0 || -sd >= refractionHeight || dot(centeredCoord, centeredCoord) < 0.0001) {\n" +
            "        return content.eval(coord);\n" +
            "    }\n" +
            "    sd = min(sd, 0.0);\n" +
            "\n" +
            "    float d = circleMap(clamp(1.0 - -sd / refractionHeight, 0.0, 1.0)) * refractionAmount;\n" +
            "    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));\n" +
            "    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + depthEffect * normalize(centeredCoord));\n" +
            "\n" +
            "    float2 refractedCoord = coord + d * grad;\n" +
            "    float dispersionIntensity = chromaticAberration * ((centeredCoord.x * centeredCoord.y) / (halfSize.x * halfSize.y));\n" +
            "    float2 dispersedCoord = d * grad * dispersionIntensity;\n" +
            "\n" +
            "    half4 color = half4(0.0);\n" +
            "\n" +
            "    half4 red = content.eval(refractedCoord + dispersedCoord);\n" +
            "    color.r += red.r / 3.5;\n" +
            "    color.a += red.a / 7.0;\n" +
            "\n" +
            "    half4 orange = content.eval(refractedCoord + dispersedCoord * (2.0 / 3.0));\n" +
            "    color.r += orange.r / 3.5;\n" +
            "    color.g += orange.g / 7.0;\n" +
            "    color.a += orange.a / 7.0;\n" +
            "\n" +
            "    half4 yellow = content.eval(refractedCoord + dispersedCoord * (1.0 / 3.0));\n" +
            "    color.r += yellow.r / 3.5;\n" +
            "    color.g += yellow.g / 3.5;\n" +
            "    color.a += yellow.a / 7.0;\n" +
            "\n" +
            "    half4 green = content.eval(refractedCoord);\n" +
            "    color.g += green.g / 3.5;\n" +
            "    color.a += green.a / 7.0;\n" +
            "\n" +
            "    half4 cyan = content.eval(refractedCoord - dispersedCoord * (1.0 / 3.0));\n" +
            "    color.g += cyan.g / 3.5;\n" +
            "    color.b += cyan.b / 3.0;\n" +
            "    color.a += cyan.a / 7.0;\n" +
            "\n" +
            "    half4 blue = content.eval(refractedCoord - dispersedCoord * (2.0 / 3.0));\n" +
            "    color.b += blue.b / 3.0;\n" +
            "    color.a += blue.a / 7.0;\n" +
            "\n" +
            "    half4 purple = content.eval(refractedCoord - dispersedCoord);\n" +
            "    color.r += purple.r / 7.0;\n" +
            "    color.b += purple.b / 3.0;\n" +
            "    color.a += purple.a / 7.0;\n" +
            "\n" +
            "    return half4(min(color.rgb, half3(color.a)), color.a);\n" +
            "}\n";

    final RuntimeShader shader=new RuntimeShader(PROGRAM);
    private Bitmap source;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);

    void configure(float w,float h,float x,float y,float height,float amount,boolean depth) {
        float radius=Math.min(w,h)*.5f;
        shader.setFloatUniform("size",w,h);
        shader.setFloatUniform("offset",-x,-y);
        shader.setFloatUniform("cornerRadii",radius,radius,radius,radius);
        shader.setFloatUniform("refractionHeight",Math.min(radius,height));
        shader.setFloatUniform("refractionAmount",-amount);
        shader.setFloatUniform("depthEffect",depth?1f:0f);
        shader.setFloatUniform("chromaticAberration",1f);
    }

    /** Motion in display coordinates, sampled in the filtered bitmap's coordinates. */
    void pill(Canvas canvas,Bitmap frame,float l,float t,float r,float b,RectF pill,float height,float amount) {
        if(frame!=source) {
            BitmapShader input=new BitmapShader(frame,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            input.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            shader.setInputShader("content",input);
            source=frame;
        }
        float sx=frame.getWidth()/(r-l),sy=frame.getHeight()/(b-t);
        configure(pill.width()*sx,pill.height()*sy,(pill.left-l)*sx,(pill.top-t)*sy,height*sy,amount*sy,false);
        paint.setShader(shader);
        canvas.translate(l,t);
        canvas.scale(1/sx,1/sy);
        canvas.drawRect(0,0,frame.getWidth(),frame.getHeight(),paint);
    }

    // Give the shader only the downsampled strip behind the controls. The
    // native glyphs are never sampled by this background effect.
    void draw(Canvas canvas,Bitmap frame,RectF rect,float amountPx) {
        int w=frame.getWidth(), h=frame.getHeight();
        if(frame!=source) {
            BitmapShader input=new BitmapShader(frame,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            input.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            shader.setInputShader("content",input);
            float amount=amountPx*w/rect.width();
            configure(w,h,0,0,amount,amount,true);
            paint.setShader(shader);
            source=frame;
        }
        int save=canvas.save();
        try {
            canvas.translate(rect.left,rect.top);
            canvas.scale(rect.width()/w,rect.height()/h);
            canvas.drawRect(0,0,w,h,paint);
        } finally { canvas.restoreToCount(save); }
    }
}
