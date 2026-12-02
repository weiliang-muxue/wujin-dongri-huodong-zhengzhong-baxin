package cn.local.winterbear;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Only an unambiguous, complete x/N observation is evidence. No OCR guesses.
 * N is the account's ordinary march capacity (1..6). Accounts with fewer
 * unlocked queues show e.g. 2/5; the denominator is read, never assumed.
 */
final class MarchCount {
    static final int MAX_CAPACITY=6;
    static final int DEFAULT_CAPACITY=6;
    private static final Pattern COUNTER=Pattern.compile("^([0-6])\\s*[/／]\\s*([1-6])$");
    static boolean valid(int used){return used>=0&&used<=MAX_CAPACITY;}
    static boolean validCapacity(int capacity){return capacity>=1&&capacity<=MAX_CAPACITY;}
    static boolean valid(int used,int capacity){return validCapacity(capacity)&&used>=0&&used<=capacity;}
    /** Returns {used, capacity}, or null for anything that is not one complete counter. */
    static int[] parse(String text){
        if(text==null)return null;
        Matcher m=COUNTER.matcher(text.trim());
        if(!m.matches())return null;
        int used=Integer.parseInt(m.group(1)),capacity=Integer.parseInt(m.group(2));
        return valid(used,capacity)?new int[]{used,capacity}:null;
    }
    static int used(String text) {
        int[] pair=parse(text);
        return pair==null?-1:pair[0];
    }
    static int capacity(String text){
        int[] pair=parse(text);
        return pair==null?-1:pair[1];
    }
    /** Scenery may contribute another OCR line; only one complete counter is evidence. */
    static int[] pairFromLines(String text){
        if(text==null)return null;
        int[] value=null;int count=0;
        for(String line:text.split("\\R")){int[] candidate=parse(line);if(candidate!=null){value=candidate;count++;}}
        return count==1?value:null;
    }
    static int fromLines(String text){
        int[] pair=pairFromLines(text);
        return pair==null?-1:pair[0];
    }
    static int capacityFromLines(String text){
        int[] pair=pairFromLines(text);
        return pair==null?-1:pair[1];
    }
    static String format(int used,int capacity){return used+"/"+capacity;}
}
