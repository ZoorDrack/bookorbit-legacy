package org.bookorbitlegacy;

import java.io.*;

/** Pull parsers otherwise materialize a whole unwrapped binary as a single TEXT token.
 * Once the first binary tag has been parsed, split long Base64 runs with empty XML
 * comments. nextToken() exposes those boundaries. Never transform the book bodies.
 */
final class BinaryChunks extends InputStream {
    private final InputStream input;
    private final byte[] raw=new byte[4096], out=new byte[4160];
    private int pos, count, run, prefix, first;
    private boolean enabled, inTag;
    private byte[] separator={'<','!','-','-','-','-','>'};
    private int unit=1;
    private long index;

    BinaryChunks(InputStream input) { this.input=input; }
    void enable() { enabled=true; }

    private boolean fill() throws IOException {
        int n=input.read(raw);
        if (n<0) return false;
        pos=count=0;
        if (prefix<2) {
            for (int i=0; i<n && prefix<2; i++) {
                first=(first<<8)|(raw[i]&255);
                if (++prefix==2 && (first==0xfffe || first==0xfeff || first==0x003c || first==0x3c00)) {
                    unit=2;
                    boolean little=first==0xfffe || first==0x3c00;
                    byte[] bytes=new byte[separator.length*2];
                    for (int k=0;k<separator.length;k++) bytes[k*2+(little ? 0 : 1)]=separator[k];
                    separator=bytes;
                }
            }
        }
        if (!enabled) {
            System.arraycopy(raw,0,out,0,n);
            index+=n;
            count=n;
            return true;
        }
        for (int i=0;i<n;i++) {
            int c=raw[i]&255;
            if (c=='<') { inTag=true; run=0; }
            else if (c=='>') { inTag=false; run=0; }
            else if (!inTag && c!=0) run++;
            out[count++]=raw[i];
            if (++index%unit==0 && run>=2048) {
                System.arraycopy(separator,0,out,count,separator.length);
                count+=separator.length;
                run=0;
            }
        }
        return count>0;
    }

    @Override public int read() throws IOException {
        return pos==count && !fill() ? -1 : out[pos++]&255;
    }

    @Override public int read(byte[] b,int off,int len) throws IOException {
        if (len==0) return 0;
        if (pos==count && !fill()) return -1;
        int n=Math.min(len,count-pos);
        System.arraycopy(out,pos,b,off,n);
        pos+=n;
        return n;
    }
}
