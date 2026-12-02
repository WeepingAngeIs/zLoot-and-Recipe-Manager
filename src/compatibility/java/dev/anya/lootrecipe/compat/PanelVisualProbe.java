package dev.anya.lootrecipe.compat;

import com.google.gson.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.FormattedCharSequence;
import static dev.anya.lootrecipe.compat.CompatFiles.*;

/** Reads original native PNGs and real widget geometry; never edits or injects a view. */
public final class PanelVisualProbe {
    private static final Minecraft MC=Minecraft.getInstance();
    private PanelVisualProbe(){}
    private record Rect(int x1,int y1,int x2,int y2,String label){
        boolean intersects(Rect other){return x1<other.x2&&x2>other.x1&&y1<other.y2&&y2>other.y1;}
    }
    private static Object field(Object o,String name)throws Exception{
        Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);
    }
    private static Object component(Object o,String name)throws Exception{
        Method m=o.getClass().getDeclaredMethod(name);m.setAccessible(true);return m.invoke(o);
    }
    private static int number(Object o,String name)throws Exception{return ((Number)field(o,name)).intValue();}
    public static JsonObject inspect(Path png,Screen screen)throws Exception{
        BufferedImage image=ImageIO.read(png.toFile());require(image!=null,"Original PNG cannot be decoded");
        JsonObject d=metadata();d.addProperty("pngWidth",image.getWidth());d.addProperty("pngHeight",image.getHeight());
        d.addProperty("originalPngReadOnly",true);
        if(screen==null){
            d.addProperty("scope","Actual dedicated-world baseline or native close result; no editor overlay");
            d.addProperty("passed",true);return d;
        }
        require(screen.getClass().getName().equals("dev.anya.lootrecipe.client.ManagerScreen"),"Unexpected screen in native panel evidence");
        int left=number(screen,"panelLeft"),top=number(screen,"panelTop");
        int width=number(screen,"panelWidth"),height=number(screen,"panelHeight");
        int bodyLeft=number(screen,"bodyLeft"),bodyRight=number(screen,"bodyRight");
        int bodyTop=number(screen,"bodyTop"),bodyBottom=number(screen,"bodyBottom");
        double clear=1.0-(double)width*height/(screen.width*screen.height);
        require(left>=8&&top>=8&&left+width<=screen.width-8&&top+height<=screen.height-8
                &&clear>=0.35,"Compact panel must leave at least 35 percent of the native world area uncovered");
        require(bodyTop>=top+40&&bodyBottom<=top+height-30&&bodyBottom>bodyTop,"Invalid panel body");
        Set<AbstractWidget> body=Collections.newSetFromMap(new IdentityHashMap<>());
        for(Object p:(List<?>)field(screen,"contentWidgets"))body.add((AbstractWidget)component(p,"widget"));
        List<Rect> visible=new ArrayList<>();
        for(var child:screen.children()){
            if(!(child instanceof AbstractWidget w)||!w.visible)continue;
            String label=w.getMessage().getString();
            require(w.getX()>=bodyLeft&&w.getX()+w.getWidth()<=bodyRight&&w.getWidth()>0,"Control outside local panel: "+label);
            int y1=w.getY(),y2=y1+w.getHeight();
            if(body.contains(w)){
                require(y2>bodyTop&&y1<bodyBottom,"Offscreen body control still visible");
                if(w instanceof Button&&(y1<bodyTop||y2>bodyBottom))
                    require(!w.active,"Partially clipped action is active");
                y1=Math.max(y1,bodyTop);y2=Math.min(y2,bodyBottom);
            }else require(y1>=top+34&&y2<=top+height-4,"Fixed control outside header/body/footer layout");
            if(w instanceof Button)require(MC.font.width(w.getMessage())<=w.getWidth()-8,"Native button label clips: "+label);
            Rect r=new Rect(w.getX(),y1,w.getX()+w.getWidth(),y2,label);
            for(Rect other:visible)require(!r.intersects(other),"Native controls overlap: "+label+" / "+other.label);
            visible.add(r);
            if(w.getClass().getSimpleName().equals("SourceRow")){
                for(String name:List.of("titleLines","subtitleLines"))
                    for(Object line:(List<?>)field(w,name))require(MC.font.width((FormattedCharSequence)line)<=w.getWidth()-12,"Source text exceeds its own row");
            }
        }
        int scroll=((Number)field(screen,"scroll")).intValue(),textLines=0;
        for(Object block:(List<?>)field(screen,"text")){
            int y=bodyTop+((Number)component(block,"offset")).intValue()-scroll;
            var line=(FormattedCharSequence)component(block,"line");
            require(MC.font.width(line)<=bodyRight-bodyLeft-24,"Wrapped body text exceeds its local backing");
            if(y+10<=bodyTop||y>=bodyBottom)continue;
            Rect r=new Rect(bodyLeft+8,Math.max(y,bodyTop),bodyLeft+8+MC.font.width(line),Math.min(y+9,bodyBottom),"body text");
            for(Rect other:visible)require(!r.intersects(other),"Rendered body text overlaps a control: "+other.label);
            textLines++;
        }
        JsonObject geometry=new JsonObject();geometry.addProperty("panelLeft",left);geometry.addProperty("panelTop",top);
        geometry.addProperty("panelWidth",width);geometry.addProperty("panelHeight",height);
        geometry.addProperty("guiWidth",screen.width);geometry.addProperty("guiHeight",screen.height);
        geometry.addProperty("uncoveredWorldFraction",clear);geometry.addProperty("visibleControls",visible.size());
        geometry.addProperty("visibleBodyTextLines",textLines);geometry.addProperty("scroll",scroll);
        geometry.addProperty("noControlOrTextOverlap",true);geometry.addProperty("partialApplyInactive",true);
        d.add("geometry",geometry);
        String baseline=screen.width==640?"00-normal-world.png":"07-compact-world.png";
        require(screen.width==640||screen.width==320,"Unexpected native GUI size");
        Path source=png.getParent().resolve(baseline);
        BufferedImage world=ImageIO.read(source.toFile());
        require(world!=null&&world.getWidth()==image.getWidth()&&world.getHeight()==image.getHeight(),"World baseline size differs");
        double sx=(double)image.getWidth()/screen.width,sy=(double)image.getHeight()/screen.height;
        int x1=(int)(4*sx),x2=(int)((left-4)*sx);
        int y1=(int)((top+44)*sy),y2=(int)((top+height-32)*sy);
        long sum=0;int matched=0,total=0,low=255,high=0;Set<Integer> colors=new HashSet<>();
        for(int y=y1;y<y2;y+=2)for(int x=x1;x<x2;x+=2){
            int old=world.getRGB(x,y),now=image.getRGB(x,y),maximum=0;
            for(int shift:new int[]{16,8,0}){int delta=Math.abs(((old>>shift)&255)-((now>>shift)&255));sum+=delta;maximum=Math.max(maximum,delta);}
            if(maximum<=3)matched++;total++;colors.add(old&0xffffff);
            int bright=(((old>>16)&255)+((old>>8)&255)+(old&255))/3;low=Math.min(low,bright);high=Math.max(high,bright);
        }
        double unchanged=(double)matched/Math.max(1,total),mae=(double)sum/Math.max(1,total*3);
        require(total>=500&&colors.size()>=32&&high-low>=40,"World comparison region has insufficient original textured scenery");
        require(unchanged>=0.97&&mae<=2.0,"Outside-panel world was dimmed, blurred or changed: match="+unchanged+" error="+mae);
        JsonObject pixels=new JsonObject();pixels.addProperty("baseline",baseline);pixels.addProperty("baselineSha256",hash(Files.readAllBytes(source)));
        pixels.addProperty("samples",total);pixels.addProperty("matchingFractionWithin3Rgb",unchanged);pixels.addProperty("meanAbsoluteRgbDifference",mae);
        pixels.addProperty("originalDistinctColors",colors.size());pixels.addProperty("originalBrightnessRange",high-low);
        pixels.addProperty("method","Read-only comparison of the native left world margin, excluding the panel, HUD and toast area; no freeze, view substitution or screenshot edits");
        pixels.addProperty("passed",true);d.add("outsideWorldPixels",pixels);
        JsonArray contrast=new JsonArray();
        contrast.add(contrast(image,sx,sy,"heading",bodyLeft,top+10,bodyRight,top+19,left+2,top+3,left+8,top+8));
        contrast.add(contrast(image,sx,sy,"footer",bodyLeft,top+height-20,bodyRight-68,top+height-11,left+2,top+height-27,left+8,top+height-22));
        d.add("textContrast",contrast);d.addProperty("passed",true);d.addProperty("scope","Actual dedicated client; native geometry, original PNG contrast and unchanged world-margin pixels");
        return d;
    }
    private static JsonObject contrast(BufferedImage image,double sx,double sy,String label,int x1,int y1,int x2,int y2,
                                       int bx1,int by1,int bx2,int by2){
        double background=0;int count=0;
        for(int y=(int)(by1*sy);y<(int)(by2*sy);y++)for(int x=(int)(bx1*sx);x<(int)(bx2*sx);x++){
            background+=luminance(image.getRGB(x,y));count++;
        }
        background/=Math.max(1,count);double brightest=0;int bright=0;
        for(int y=(int)(y1*sy);y<(int)(y2*sy);y++)for(int x=(int)(x1*sx);x<(int)(x2*sx);x++){
            double value=luminance(image.getRGB(x,y));brightest=Math.max(brightest,value);if(value>0.35)bright++;
        }
        double ratio=(brightest+0.05)/(background+0.05);
        require(ratio>=4.5&&bright>=15*sx*sy,"Original "+label+" text has insufficient contrast or is obscured");
        JsonObject d=new JsonObject();d.addProperty("region",label);d.addProperty("contrastRatio",ratio);
        d.addProperty("brightPixels",bright);d.addProperty("minimumRatio",4.5);d.addProperty("passed",true);return d;
    }
    private static double luminance(int color){
        double[] c={((color>>16)&255)/255.0,((color>>8)&255)/255.0,(color&255)/255.0};
        for(int i=0;i<3;i++)c[i]=c[i]<=0.04045?c[i]/12.92:Math.pow((c[i]+0.055)/1.055,2.4);
        return 0.2126*c[0]+0.7152*c[1]+0.0722*c[2];
    }
}
