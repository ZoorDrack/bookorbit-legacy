package org.bookorbitlegacy;

import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.util.*;

/** Plain-text FB2 first body, with title offsets. No HTML, scripting or remote resources. */
final class Fb2 {
    static final class Chapter {
        final String title; final int offset;
        Chapter(String title,int offset){this.title=title;this.offset=offset;}
    }
    final String text; final List<Chapter> chapters;
    private Fb2(String text,List<Chapter> chapters){this.text=text;this.chapters=chapters;}
    static Fb2 parse(File file)throws Exception{
        InputStream in=new BufferedInputStream(new FileInputStream(file));
        try{return parse(in);}finally{in.close();}
    }
    static Fb2 parse(InputStream in)throws Exception{
        XmlPullParser p=Xml.newPullParser();
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);
        p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);
        p.setInput(in,null);
        StringBuilder text=new StringBuilder(); List<Chapter> chapters=new ArrayList<Chapter>();
        int body=-1, title=-1, titleOffset=0, paragraph=-1; boolean root=false, done=false, hasText=false;
        StringBuilder titleText=new StringBuilder();
        for(int e=p.getEventType();e!=XmlPullParser.END_DOCUMENT;e=p.nextToken()){
            if(e==XmlPullParser.DOCDECL)throw new IOException("DTD в FB2 не поддерживается");
            if(e==XmlPullParser.START_TAG){
                String tag=p.getName();int depth=p.getDepth();
                if(depth==1){root="FictionBook".equals(tag);if(!root)throw new IOException("Это не обычный FB2-файл");}
                if(body<0&&!done&&depth==2&&"body".equals(tag)){body=depth;continue;}
                if(body<0)continue;
                if("title".equals(tag)&&title<0){newline(text);title=depth;titleOffset=text.length();titleText.setLength(0);}
                if(isParagraph(tag)){newline(text);paragraph=depth;}
                if("empty-line".equals(tag))text.append('\n');
            }else if(e==XmlPullParser.TEXT||e==XmlPullParser.CDSECT||e==XmlPullParser.ENTITY_REF){
                if(body>=0&&(paragraph>=0||title>=0)){
                    String s=p.getText();if(s!=null){s=s.replaceAll("[\\t\\r\\n ]+"," ");text.append(s);
                        if (!hasText && !s.trim().isEmpty()) hasText=true;
                        if (title>=0 && titleText.length()<200) titleText.append(s,0,Math.min(s.length(),200-titleText.length()));}
                    if(text.length()>4*1024*1024)throw new IOException("Текст слишком большой для прототипа (4 млн символов)");
                }
            }else if(e==XmlPullParser.END_TAG){
                if(body<0)continue;
                int depth=p.getDepth();
                if(depth==paragraph){newline(text);paragraph=-1;if(title>=0)titleText.append(' ');}
                if(depth==title){String s=titleText.toString().trim();if(!s.isEmpty() && chapters.size()<3000)chapters.add(new Chapter(s,titleOffset));title=-1;newline(text);}
                if(depth==body){body=-1;done=true;break;}
            }
        }
        if(!root||!hasText)throw new IOException("В FB2 не найден текст основной части");
        return new Fb2(text.toString(),chapters);
    }
    private static boolean isParagraph(String s){return "p".equals(s)||"v".equals(s)||"subtitle".equals(s)||"text-author".equals(s)||"date".equals(s)||"td".equals(s)||"th".equals(s);}
    private static void newline(StringBuilder s){if(s.length()>0&&s.charAt(s.length()-1)!='\n')s.append('\n');}
}
