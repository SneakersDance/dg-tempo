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

/** Every language has every string, with the same placeholders: a wrong one would crash the app mid-session. */
public class LanguagesTest {
    private static final File RES = new File("src/main/res");
    private static final Pattern SPEC = Pattern.compile("%(?:(\\d+)\\$)?([.\\d]*[a-zA-Z%])");

    private static NodeList read(File f, String tag) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).getElementsByTagName(tag);
    }

    private static Map<String, Element> strings(String dir) throws Exception {
        Map<String, Element> m = new TreeMap<>();
        NodeList l = read(new File(RES, dir + "/strings.xml"), "string");
        for (int i = 0; i < l.getLength(); i++) {
            Element e = (Element) l.item(i);
            assertNull(dir + " has " + e.getAttribute("name") + " twice", m.put(e.getAttribute("name"), e));
        }
        return m;
    }

    private static List<String> specs(Element e) {
        List<String> out = new ArrayList<>();
        if ("false".equals(e.getAttribute("formatted"))) return out;
        Matcher m = SPEC.matcher(e.getTextContent());
        while (m.find()) out.add((m.group(1) == null ? "" : m.group(1)) + m.group(2));
        Collections.sort(out);
        return out;
    }

    @Test public void everyLanguageIsComplete() throws Exception {
        Map<String, Element> en = strings("values");
        Set<String> wanted = new TreeSet<>(en.keySet());
        wanted.remove("version_fmt");
        Set<String> tags = new TreeSet<>();
        for (File d : Objects.requireNonNull(RES.listFiles())) {
            if (!new File(d, "strings.xml").exists()) continue;
            Map<String, Element> m = strings(d.getName());
            tags.add(m.get("lang_tag").getTextContent());
            if (d.getName().equals("values")) continue;
            assertEquals(d.getName(), wanted, new TreeSet<>(m.keySet()));
            for (String k : wanted) {
                assertEquals(d.getName() + " " + k, specs(en.get(k)), specs(m.get(k)));
                assertEquals(d.getName() + " " + k, en.get(k).getAttribute("formatted"), m.get(k).getAttribute("formatted"));
                assertFalse(d.getName() + " " + k + " is empty", m.get(k).getTextContent().trim().isEmpty());
            }
        }
        Set<String> listed = new TreeSet<>(), config = new TreeSet<>();
        for (String[] l : Lang.ALL) listed.add(l[0]);
        NodeList l = read(new File(RES, "xml/locales_config.xml"), "locale");
        for (int i = 0; i < l.getLength(); i++) config.add(((Element) l.item(i)).getAttribute("android:name"));
        assertEquals("res/values-*/ and Lang.java", listed, tags);
        assertEquals("locales_config.xml and Lang.java", listed, config);
    }

    /** Every language has every <plurals>, each with an "other" form and the English placeholders in every form. */
    @Test public void everyLanguageHasThePlurals() throws Exception {
        Map<String, List<Element>> en = plurals("values");
        assertFalse(en.isEmpty());
        for (File d : Objects.requireNonNull(RES.listFiles())) {
            if (!new File(d, "strings.xml").exists()) continue;
            Map<String, List<Element>> m = plurals(d.getName());
            assertEquals(d.getName(), en.keySet(), m.keySet());
            for (String k : en.keySet()) {
                List<String> want = specs(en.get(k).get(0));
                Set<String> quantities = new HashSet<>();
                for (Element item : m.get(k)) {
                    assertTrue(d.getName() + " " + k + " has a quantity twice", quantities.add(item.getAttribute("quantity")));
                    assertEquals(d.getName() + " " + k + " " + item.getAttribute("quantity"), want, specs(item));
                    assertFalse(d.getName() + " " + k + " is empty", item.getTextContent().trim().isEmpty());
                }
                assertTrue(d.getName() + " " + k + " has no \"other\"", quantities.contains("other"));
            }
        }
    }

    private static Map<String, List<Element>> plurals(String dir) throws Exception {
        Map<String, List<Element>> m = new TreeMap<>();
        NodeList l = read(new File(RES, dir + "/strings.xml"), "plurals");
        for (int i = 0; i < l.getLength(); i++) {
            Element e = (Element) l.item(i);
            List<Element> items = new ArrayList<>();
            NodeList it = e.getElementsByTagName("item");
            for (int j = 0; j < it.getLength(); j++) items.add((Element) it.item(j));
            assertNull(dir + " has " + e.getAttribute("name") + " twice", m.put(e.getAttribute("name"), items));
        }
        return m;
    }

    @Test public void everyWaveformHasAName() throws Exception {
        Set<String> names = strings("values").keySet();
        assertTrue(names.contains("wf_" + Waveforms.SIMPLE_ID.toLowerCase(Locale.ROOT)));
        for (Waveforms.Waveform[] table : new Waveforms.Waveform[][]{Waveforms.COYOTE, Waveforms.OPOSSUM})
            for (Waveforms.Waveform w : table) assertTrue(w.id, names.contains("wf_" + w.id.toLowerCase(Locale.ROOT)));
    }

    @Test public void everyGestureHasANameInEveryLanguage() throws Exception {
        for (File d : Objects.requireNonNull(RES.listFiles())) {
            File f = new File(d, "strings.xml");
            if (!f.exists()) continue;
            assertEquals(d.getName(), 1, read(f, "string-array").getLength());
            Set<String> names = new HashSet<>();
            NodeList l = ((Element) read(f, "string-array").item(0)).getElementsByTagName("item");   // not the <plurals> items
            for (int i = 0; i < l.getLength(); i++) names.add(l.item(i).getTextContent().trim());
            assertFalse(d.getName(), names.contains(""));
            assertEquals(d.getName(), GestureLib.BUILT_IN.length, names.size());
        }
    }
}
