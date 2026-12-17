package com.fortegt.obd;

import android.graphics.*;

/** Build the outline and shader once per view, outside the dashboard refresh loop. */
final class AndroidBadge implements GtMark.Outline {
    private final Path path=new Path();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Bitmap badge=Bitmap.createBitmap(624,104,Bitmap.Config.ARGB_8888);
    private final RectF box=new RectF();
    private static Shader gloss(int[] colors){
        return new LinearGradient(0,0,8,GtMark.HEIGHT,colors,GtMark.LIGHT,Shader.TileMode.CLAMP);
    }
    AndroidBadge(){
        GtMark.trace(this);
        Canvas canvas=new Canvas(badge);
        canvas.scale(.5f,.5f);
        paint.setShader(gloss(GtMark.FACE));
        canvas.drawPath(path,paint);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        for(int i=0;i<GtMark.INK.length;i++){
            paint.setColor(GtMark.INK[i]==0?Color.WHITE:GtMark.INK[i]);
            paint.setShader(i==2?gloss(GtMark.RED):i==3?gloss(GtMark.SHINE):null);
            paint.setStrokeWidth(GtMark.STROKE[i]);
            canvas.save();
            canvas.translate(0,GtMark.OFFSET[i]);
            canvas.drawPath(path,paint);
            canvas.restore();
        }
        paint.reset();
        paint.setFilterBitmap(true);
    }
    public void move(float x,float y){path.moveTo(x,y);}
    public void line(float x,float y){path.lineTo(x,y);}
    public void curve(float a,float b,float c,float d,float x,float y){path.cubicTo(a,b,c,d,x,y);}
    public void close(){path.close();}

    void draw(Canvas canvas,float x,float y,float width){
        box.set(x,y,x+width,y+width/6f);
        canvas.drawBitmap(badge,null,box,paint);
    }
}
