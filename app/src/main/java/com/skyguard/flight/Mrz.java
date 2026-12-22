package com.skyguard.flight;

import java.time.LocalDate;
import java.util.Locale;

final class Mrz {
    static String[] parse(String raw) {
        java.util.List<String> lines=new java.util.ArrayList<>();
        for(String line:raw.toUpperCase(Locale.ROOT).split("\\R")){
            String s=line.replace("\u00ab","<<").replace('\u2039','<').replaceAll("[^A-Z0-9<]","");
            if(s.length()>=4 && !s.matches("<+")) lines.add(s);
        }
        for(int i=0;i+1<lines.size();i++){
            String a=lines.get(i), b=lines.get(i+1);
            char type=a.charAt(0);
            boolean card="IAC".indexOf(type)>=0;
            if(!card && type!='P' && type!='V') continue;
            if(card && a.length()>=15 && b.length()>=15 && i+2<lines.size()){
                String[] result=read(lines.get(i+2),a.substring(5,15),b,0,8,"TD1",a.substring(2,5),b.length()>=18?b.substring(15,18):"");
                if(result!=null)return result;
            }
            if(a.length()<8 || b.length()<28)continue;
            String format=card?"TD2":type=='P'?"TD3":
                Math.max(a.length(),b.length())>36?"MRV-A":
                Math.max(a.length(),b.length())==36?"MRV-B":"MRV";
            String[] result=read(a.substring(5),b.substring(0,10),b,13,21,format,a.substring(2,5),b.substring(10,13));
            if(result!=null)return result;
        }
        return null;
    }

    static String[] read(String names,String doc,String line,int dob,int exp,String format,String issuer,String nationality){
        String[] parts=names.split("<<",3);
        if(parts.length<2)return null;
        String family=clean(parts[0]), given=clean(parts[1]);
        if(!family.matches("[A-Z ]+") || !given.matches("[A-Z ]+"))return null;
        String number=doc.substring(0,9);
        String birth=numeric(line.substring(dob,dob+6)), expiry=numeric(line.substring(exp,exp+6));
        if(!number.matches("[A-Z0-9]+<*") || !valid(number,doc.charAt(9)) ||
            !valid(birth,line.charAt(dob+6)) || !valid(expiry,line.charAt(exp+6)))return null;
        try{
            return new String[]{given,family,date(birth,true),number.replace("<",""),date(expiry,false),format,clean(issuer),clean(nationality)};
        }catch(RuntimeException badDate){return null;}
    }

    static String clean(String s) { return s.replaceAll("<+"," ").trim(); }
    static String numeric(String s) {
        return s.replace('O','0').replace('I','1').replace('B','8').replace('S','5').replace('Z','2');
    }
    static boolean valid(String s, char check) {
        int sum=0;
        int[] weights={7,3,1};
        for(int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            sum+=(c=='<'?0:Character.digit(c,36))*weights[i%3];
        }
        return numeric(""+check).equals(""+sum%10);
    }
    static String date(String s, boolean birth) {
        LocalDate today=LocalDate.now();
        int y=2000+Integer.parseInt(s.substring(0,2));
        int m=Integer.parseInt(s.substring(2,4)), d=Integer.parseInt(s.substring(4));
        if (birth ? LocalDate.of(y,m,d).isAfter(today) : y>today.getYear()+30) y-=100;
        return String.format(Locale.ROOT,"%1$td.%1$tm.%1$tY",LocalDate.of(y,m,d));
    }
}
