package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import java.io.File;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Multiple Choice Trivia texts are English and Chinese only for now (owner decision 2026-12-24); the other languages
 * fall back to English. They live in strings_trivia.xml so LanguagesTest (strings.xml must be complete) still holds;
 * this checks every Chinese file has every trivia string with the same placeholders, and that the clips exist.
 */
public class TriviaStringsTest {
    private static final File RES = new File("src/main/res");
    private static final Pattern SPEC = Pattern.compile("%(?:(\\d+)\\$)?([.\\d]*[a-zA-Z%])");

    private static Map<String, String> strings(String dir) throws Exception {
        Map<String, String> m = new TreeMap<>();
        NodeList l = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new File(RES, dir + "/strings_trivia.xml")).getElementsByTagName("string");
        for (int i = 0; i < l.getLength(); i++) { Element e = (Element) l.item(i); m.put(e.getAttribute("name"), e.getTextContent()); }
        return m;
    }

    private static List<String> specs(String s) {
        List<String> out = new ArrayList<>();
        Matcher m = SPEC.matcher(s);
        while (m.find()) out.add((m.group(1) == null ? "" : m.group(1)) + m.group(2));
        Collections.sort(out);
        return out;
    }

    @Test public void chineseIsComplete() throws Exception {
        Map<String, String> en = strings("values");
        assertTrue(en.containsKey("tr_name"));
        assertEquals("Multiple Choice Trivia", en.get("tr_name"));
        for (String dir : new String[]{"values-zh", "values-zh-rTW", "values-zh-rHK"}) {
            Map<String, String> zh = strings(dir);
            assertEquals(dir, en.keySet(), zh.keySet());
            for (String k : en.keySet()) {
                assertEquals(dir + " " + k, specs(en.get(k)), specs(zh.get(k)));
                assertFalse(dir + " " + k, zh.get(k).trim().isEmpty());
            }
        }
        assertEquals("有罚竞猜", strings("values-zh").get("tr_name"));
        assertEquals("有罰競猜", strings("values-zh-rTW").get("tr_name"));
    }

    @Test public void soundsAreBundled() {
        for (String w : new String[]{"correct", "wrong", "timeup", "3", "2", "1"})
            for (String l : new String[]{"en", "zh"}) assertTrue(w + " " + l, new File(RES, "raw/say_" + w + "_" + l + ".ogg").isFile());
        assertTrue(new File(RES, "raw/siren.ogg").isFile());
    }
}
