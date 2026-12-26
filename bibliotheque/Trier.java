package com.routecontee.app;
import java.io.*;import java.nio.charset.StandardCharsets;import java.util.*;
/** Même tri et même nettoyage que l'application. Entrée et sortie : titre \t longueur \t texte. */
public class Trier {
    public static void main(String[] a) throws Exception {
        BufferedReader in=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8));PrintStream out=new PrintStream(System.out,true,"UTF-8");
        for(String l;(l=in.readLine())!=null;){String[] p=l.split("\t",-1);boolean ok=NarrationLogic.isAcceptable(p[0],Integer.parseInt(p[1]),p[2]);out.println((ok?"1":"0")+"\t"+NarrationLogic.clean(p[2]));}
    }
}
