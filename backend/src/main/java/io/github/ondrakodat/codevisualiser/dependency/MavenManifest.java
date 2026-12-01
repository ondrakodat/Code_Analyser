package io.github.ondrakodat.codevisualiser.dependency;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

record MavenManifest(String path, String group, String artifact, String version, Parent parent,
                     Map<String, String> properties, List<String> modules, List<Declaration> dependencies,
                     List<Declaration> managedDependencies) {

    static MavenManifest parse(String path, byte[] input) throws IOException {
        Element project;
        try {
            var factory = DocumentBuilderFactory.newDefaultInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler() {
                @Override
                public void error(SAXParseException exception) throws SAXException {
                    throw exception;
                }

                @Override
                public void fatalError(SAXParseException exception) throws SAXException {
                    throw exception;
                }
            });
            project = builder.parse(new ByteArrayInputStream(input)).getDocumentElement();
        } catch (ParserConfigurationException exception) {
            throw new IllegalStateException("Maven XML parser configuration failed", exception);
        } catch (SAXException exception) {
            throw new IOException("Invalid Maven manifest");
        }
        if (!"project".equals(project.getLocalName())) {
            throw new IOException("Invalid Maven manifest");
        }

        Element parent = child(project, "parent");
        Parent declaredParent = parent == null ? null : new Parent(text(parent, "groupId"), text(parent, "artifactId"),
                text(parent, "version"), child(parent, "relativePath") == null ? "../pom.xml" : text(parent, "relativePath"));
        Map<String, String> properties = new LinkedHashMap<>();
        for (Element property : children(child(project, "properties"), null)) {
            if (ManifestValues.name(property.getLocalName()) != null) {
                properties.put(property.getLocalName(), content(property));
            }
        }
        List<String> modules = children(child(project, "modules"), "module").stream().map(MavenManifest::content)
                .toList();
        return new MavenManifest(path, text(project, "groupId"), text(project, "artifactId"), text(project, "version"),
                declaredParent, properties, modules, dependencies(child(project, "dependencies")),
                dependencies(child(child(project, "dependencyManagement"), "dependencies")));
    }

    private static List<Declaration> dependencies(Element dependencies) {
        return children(dependencies, "dependency").stream().map(dependency -> new Declaration(
                text(dependency, "groupId"), text(dependency, "artifactId"), text(dependency, "version"),
                text(dependency, "scope"), text(dependency, "type"), text(dependency, "classifier"))).toList();
    }

    private static String text(Element parent, String name) {
        Element child = child(parent, name);
        return child == null ? null : content(child);
    }

    private static String content(Element element) {
        StringBuilder text = new StringBuilder();
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node.getNodeType() == Node.TEXT_NODE || node.getNodeType() == Node.CDATA_SECTION_NODE) {
                text.append(node.getNodeValue());
            }
        }
        return text.toString().strip();
    }

    private static Element child(Element parent, String name) {
        if (parent != null) {
            for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element element && name.equals(element.getLocalName())) {
                    return element;
                }
            }
        }
        return null;
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> matches = new ArrayList<>();
        if (parent != null) {
            for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element element && (name == null || name.equals(element.getLocalName()))) {
                    matches.add(element);
                }
            }
        }
        return matches;
    }

    record Parent(String group, String artifact, String version, String relativePath) {
    }

    record Declaration(String group, String artifact, String version, String scope, String type, String classifier) {
    }
}
