package sn.gouv.mfp.workflow.service.document;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import sn.gouv.mfp.workflow.exception.WorkflowValidationException;

/**
 * Lecture d'un modèle DOCX : paragraphes du corps et placeholders {@code ${...}}.
 * <p>
 * Aucune bibliothèque Office n'est nécessaire : un DOCX est une archive ZIP dont
 * {@code word/document.xml} porte le texte. Les entités externes et les DTD sont
 * désactivées, et la taille décompressée du document est plafonnée.
 */
@Component
public class DocxTemplateParser {

    private static final String WORD_NS =
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String DOCUMENT_ENTRY = "word/document.xml";
    private static final String CONTENT_TYPES_ENTRY = "[Content_Types].xml";
    private static final int MAX_DOCUMENT_XML_BYTES = 8 * 1024 * 1024;
    private static final Pattern PLACEHOLDER =
            Pattern.compile("\\$\\{([A-Za-z0-9_.-]{1,80})}");

    /** Paragraphes du corps, dans l'ordre du document. */
    public List<String> paragraphs(byte[] content) {
        if (content == null || content.length < 4
                || content[0] != 'P' || content[1] != 'K') {
            throw new WorkflowValidationException(
                    "Le modèle doit être un fichier DOCX (archive ZIP valide).");
        }
        byte[] xml = readDocumentXml(content);
        Document document = parse(xml);
        NodeList paragraphs = document.getElementsByTagNameNS(WORD_NS, "p");
        List<String> result = new ArrayList<>();
        for (int index = 0; index < paragraphs.getLength(); index++) {
            StringBuilder text = new StringBuilder();
            appendText(paragraphs.item(index), text);
            result.add(text.toString());
        }
        return result;
    }

    /** Placeholders distincts, dans leur ordre d'apparition. */
    public List<String> placeholders(byte[] content) {
        Set<String> found = new LinkedHashSet<>();
        for (String paragraph : paragraphs(content)) {
            Matcher matcher = PLACEHOLDER.matcher(paragraph);
            while (matcher.find()) {
                found.add(matcher.group(1));
            }
        }
        return List.copyOf(found);
    }

    public static Pattern placeholderPattern() {
        return PLACEHOLDER;
    }

    private static byte[] readDocumentXml(byte[] content) {
        boolean contentTypes = false;
        byte[] document = null;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (CONTENT_TYPES_ENTRY.equals(entry.getName())) {
                    contentTypes = true;
                }
                if (!DOCUMENT_ENTRY.equals(entry.getName())) {
                    continue;
                }
                document = readBounded(zip);
            }
        } catch (IOException e) {
            throw new WorkflowValidationException(
                    "Le modèle DOCX est illisible : " + e.getMessage());
        }
        if (!contentTypes || document == null) {
            throw new WorkflowValidationException(
                    "Le fichier n'est pas un modèle DOCX exploitable "
                            + "([Content_Types].xml ou word/document.xml absent).");
        }
        return document;
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) >= 0) {
            total += read;
            if (total > MAX_DOCUMENT_XML_BYTES) {
                throw new WorkflowValidationException(
                        "Le corps du modèle DOCX dépasse la taille maximale autorisée.");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static Document parse(byte[] xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        } catch (Exception e) {
            throw new WorkflowValidationException("Le corps du modèle DOCX est invalide.");
        }
    }

    private static void appendText(Node node, StringBuilder out) {
        if (node.getNodeType() == Node.ELEMENT_NODE) {
            Element element = (Element) node;
            String name = element.getLocalName() == null ? element.getNodeName() : element.getLocalName();
            if ("tab".equals(name)) {
                out.append('\t');
                return;
            }
            if ("br".equals(name) || "cr".equals(name)) {
                out.append('\n');
                return;
            }
            if ("t".equals(name)) {
                out.append(element.getTextContent());
                return;
            }
        }
        NodeList children = node.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            appendText(children.item(index), out);
        }
    }
}
