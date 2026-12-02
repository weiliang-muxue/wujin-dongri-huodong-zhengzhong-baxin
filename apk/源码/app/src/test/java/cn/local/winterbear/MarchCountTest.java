package cn.local.winterbear;
import org.junit.Test;
import static org.junit.Assert.*;
public class MarchCountTest {
    @Test public void acceptsEveryValidNumerator(){for(int i=0;i<=6;i++)assertEquals(i,MarchCount.used(i+"/6"));}
    @Test public void permitsWhitespaceAndFullwidthSlash(){assertEquals(5,MarchCount.used(" 5 ／ 6\n"));}
    @Test public void rejectsMissingOrAmbiguousEvidence(){for(String s:new String[]{"","5","/6","?/6","S/6","5/8","7/6","-1/6","15/6","5/6 6/6","行军5/6","152810/152810"})assertEquals(s,-1,MarchCount.used(s));}
    @Test public void nullIsUnknown(){assertEquals(-1,MarchCount.used(null));}
    @Test public void backgroundNameOnAnotherLineDoesNotHideCounter(){assertEquals(3,MarchCount.fromLines("3/6\n[Ben]军工大亨"));}
    @Test public void multipleCounterLinesRemainAmbiguous(){assertEquals(-1,MarchCount.fromLines("3/6\n4/6"));assertEquals(-1,MarchCount.fromLines("3/6\n3/6"));}
    @Test public void readsSmallerCapacities(){
        assertEquals(2,MarchCount.used("2/5"));assertEquals(5,MarchCount.capacity("2/5"));
        assertEquals(5,MarchCount.used("5/5"));assertEquals(3,MarchCount.capacity("1 ／ 3"));
        assertArrayEquals(new int[]{4,5},MarchCount.pairFromLines("4/5\n[Ben]军工大亨"));
        assertEquals(6,MarchCount.capacityFromLines("3/6"));
    }
    @Test public void rejectsNumeratorAboveCapacityOrZeroCapacity(){
        for(String s:new String[]{"6/5","4/3","0/0","1/0","2/7"}){assertEquals(s,-1,MarchCount.used(s));assertNull(s,MarchCount.parse(s));}
        assertTrue(MarchCount.valid(5,5));assertFalse(MarchCount.valid(6,5));assertFalse(MarchCount.valid(0,7));
    }
    @Test public void mixedCapacityLinesRemainAmbiguous(){assertNull(MarchCount.pairFromLines("2/5\n2/6"));}
    @Test public void embeddedOrIncompleteCountersAreNotExtracted(){for(String s:new String[]{"行军3/6","[Ben]3/6","13/6","3/8","3/6 4/6","3\n/6"})assertEquals(s,-1,MarchCount.fromLines(s));}
}
