/*
 * Copyright 2017-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.validation.xml;

import io.micronaut.core.annotation.Internal;
import io.micronaut.validation.bootstrap.BootstrapConfigurationLoader;
import io.micronaut.validation.bootstrap.DefaultBootstrapConfiguration;
import jakarta.validation.BootstrapConfiguration;
import jakarta.validation.ValidationException;
import jakarta.validation.valueextraction.ValueExtractorDeclarationException;
import jakarta.validation.executable.ExecutableType;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static io.micronaut.validation.xml.XmlMappingSupport.localName;

/**
 * Internal ServiceLoader entry that loads {@code META-INF/validation.xml} using
 * secure JDK XML APIs when the optional XML module is present.
 *
 * @since 5.3.0
 */
@Internal
public final class ValidationXmlBootstrapConfigurationLoader implements BootstrapConfigurationLoader {

    private static final String VALIDATION_XML = "META-INF/validation.xml";
    private static final Set<String> SUPPORTED_CONFIGURATION_VERSIONS = Set.of("1.0", "1.1", "2.0", "3.0", "3.1");
    private static final Set<String> ROOT_ELEMENT_NAMES = Set.of(
        "default-provider",
        "message-interpolator",
        "traversable-resolver",
        "constraint-validator-factory",
        "parameter-name-provider",
        "clock-provider",
        "value-extractor",
        "constraint-mapping",
        "executable-validation",
        "property"
    );

    /** Creates a validation XML bootstrap configuration loader. */
    public ValidationXmlBootstrapConfigurationLoader() {
        // Public no-arg constructor required by ServiceLoader.
    }

    @Override
    public Optional<BootstrapConfiguration> load(ClassLoader classLoader) {
        try {
            Set<URL> resources = new LinkedHashSet<>(Collections.list(classLoader.getResources(VALIDATION_XML)));
            if (resources.isEmpty()) {
                return Optional.empty();
            }
            if (resources.size() > 1) {
                throw new ValidationException("Multiple META-INF/validation.xml resources found: " + resources);
            }
            try (InputStream inputStream = resources.iterator().next().openStream()) {
                return Optional.of(parse(inputStream));
            }
        } catch (IOException e) {
            throw new ValidationException("Cannot read " + VALIDATION_XML, e);
        }
    }

    /**
     * Parses a validation XML stream.
     *
     * @param inputStream The input stream
     * @return The bootstrap configuration
     */
    public BootstrapConfiguration parse(InputStream inputStream) {
        try {
            Document document = SecureXmlDocumentBuilder.parse(inputStream);
            Element root = document.getDocumentElement();
            XmlMappingSupport.validateVersion(root, SUPPORTED_CONFIGURATION_VERSIONS, "validation.xml");
            XmlMappingSupport.validateRootElements(root, ROOT_ELEMENT_NAMES, "validation.xml");
            Map<String, String> properties = new LinkedHashMap<>();
            Set<String> valueExtractors = new LinkedHashSet<>();
            Set<String> constraintMappings = new LinkedHashSet<>();
            Set<ExecutableType> executableTypes = new LinkedHashSet<>();
            boolean executableValidationEnabled = true;
            String defaultProvider = null;
            String constraintValidatorFactory = null;
            String messageInterpolator = null;
            String traversableResolver = null;
            String parameterNameProvider = null;
            String clockProvider = null;

            NodeList children = root.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                Node node = children.item(i);
                if (!(node instanceof Element element)) {
                    continue;
                }
                switch (localName(element)) {
                    case "default-provider" -> defaultProvider = XmlMappingSupport.text(element);
                    case "constraint-validator-factory" -> constraintValidatorFactory = XmlMappingSupport.text(element);
                    case "message-interpolator" -> messageInterpolator = XmlMappingSupport.text(element);
                    case "traversable-resolver" -> traversableResolver = XmlMappingSupport.text(element);
                    case "parameter-name-provider" -> parameterNameProvider = XmlMappingSupport.text(element);
                    case "clock-provider" -> clockProvider = XmlMappingSupport.text(element);
                    case "value-extractor" -> {
                        String valueExtractor = XmlMappingSupport.text(element);
                        // listed twice, an extractor is declared twice, as the reference implementation reports it
                        if (!valueExtractors.add(valueExtractor)) {
                            throw new ValueExtractorDeclarationException("Value extractor " + valueExtractor + " is listed more than once in validation.xml");
                        }
                    }
                    case "constraint-mapping" -> constraintMappings.add(XmlMappingSupport.text(element));
                    case "property" -> properties.put(element.getAttribute("name"), XmlMappingSupport.text(element));
                    case "executable-validation" -> {
                        if (element.hasAttribute("enabled")) {
                            executableValidationEnabled = XmlMappingSupport.xsdBoolean(element.getAttribute("enabled"));
                        }
                        executableTypes.addAll(executableTypes(element));
                    }
                    default -> {
                        // validateRootElements rejects unknown elements before this switch.
                    }
                }
            }
            if (executableTypes.isEmpty()) {
                executableTypes.add(ExecutableType.CONSTRUCTORS);
                executableTypes.add(ExecutableType.NON_GETTER_METHODS);
            }
            executableTypes = normalizeExecutableTypes(executableTypes);
            // after the checks above, whose messages are more specific than the schema's
            XmlMappingSupport.validateSchema(document, "validation-configuration", "validation.xml");
            return new DefaultBootstrapConfiguration(
                defaultProvider,
                constraintValidatorFactory,
                messageInterpolator,
                traversableResolver,
                parameterNameProvider,
                clockProvider,
                Set.copyOf(valueExtractors),
                Set.copyOf(constraintMappings),
                executableValidationEnabled,
                Set.copyOf(executableTypes),
                Map.copyOf(properties)
            );
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new ValidationException("Cannot parse " + VALIDATION_XML, e);
        }
    }

    private static Set<ExecutableType> normalizeExecutableTypes(Set<ExecutableType> executableTypes) {
        if (executableTypes.contains(ExecutableType.ALL)) {
            return Set.of(ExecutableType.CONSTRUCTORS, ExecutableType.GETTER_METHODS, ExecutableType.NON_GETTER_METHODS);
        }
        boolean noneConfigured = executableTypes.contains(ExecutableType.NONE);
        executableTypes.remove(ExecutableType.NONE);
        if (noneConfigured && executableTypes.isEmpty()) {
            return Set.of();
        }
        if (executableTypes.isEmpty()) {
            throw new ValidationException("At least one executable type must be configured");
        }
        return Set.copyOf(executableTypes);
    }

    private static Set<ExecutableType> executableTypes(Element executableValidation) {
        Set<ExecutableType> executableTypes = new LinkedHashSet<>();
        NodeList children = executableValidation.getChildNodes();
        boolean defaultTypesConfigured = false;
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (!(node instanceof Element element) || !"default-validated-executable-types".equals(localName(element))) {
                continue;
            }
            defaultTypesConfigured = true;
            addExecutableTypes(executableTypes, element);
        }
        if (defaultTypesConfigured && executableTypes.isEmpty()) {
            throw new ValidationException("At least one executable type must be configured");
        }
        return executableTypes;
    }

    private static void addExecutableTypes(Set<ExecutableType> executableTypes, Element element) {
        NodeList typeNodes = element.getChildNodes();
        for (int j = 0; j < typeNodes.getLength(); j++) {
            Node typeNode = typeNodes.item(j);
            if (typeNode instanceof Element typeElement && "executable-type".equals(localName(typeElement))) {
                executableTypes.add(executableType(XmlMappingSupport.text(typeElement)));
            }
        }
    }

    private static ExecutableType executableType(String executableType) {
        return switch (executableType.replace('-', '_').toUpperCase(Locale.ROOT)) {
            case "ALL" -> ExecutableType.ALL;
            case "NONE" -> ExecutableType.NONE;
            case "IMPLICIT" -> ExecutableType.IMPLICIT;
            case "CONSTRUCTORS" -> ExecutableType.CONSTRUCTORS;
            case "GETTER_METHODS" -> ExecutableType.GETTER_METHODS;
            case "NON_GETTER_METHODS" -> ExecutableType.NON_GETTER_METHODS;
            default -> throw new ValidationException("Invalid executable type in validation.xml: " + executableType);
        };
    }

}
