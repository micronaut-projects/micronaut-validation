/*
 * Copyright 2017-2020 original authors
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
package io.micronaut.validation.validator.messages;

import io.micronaut.context.MessageSource;
import org.jspecify.annotations.Nullable;
import io.micronaut.core.util.ArgumentUtils;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import io.micronaut.validation.validator.MessageAttributes;
import jakarta.validation.MessageInterpolator;

import java.util.HashMap;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The default error messages.
 *
 * @author graemerocher
 * @since 1.2
 */
@Singleton
public class DefaultMessageInterpolator implements MessageInterpolator {

    // how deep bundle messages are interpolated within one another: a message referring to itself stops there
    private static final int MAX_BUNDLE_DEPTH = 10;

    private static final char QUOT = '\\';
    private static final char L_BRACE = '{';
    private static final char R_BRACE = '}';
    private static final char DOLL_BRACE = '$';
    private static final Pattern CONDITIONAL = Pattern.compile("\\s*(\\w+)\\s*==\\s*(true|false)\\s*\\?\\s*'([^']*)'\\s*:\\s*'([^']*)'\\s*");

    @Nullable
    private final InterpolatorLocaleResolver interpolatorLocaleResolver;

    private final MessageSource messageSource;

    /**
     *
     * @param messageSource Message Source
     * @param interpolatorLocaleResolver Interpolator Locale Resolver
     */
    @Inject
    public DefaultMessageInterpolator(MessageSource messageSource,
                                      @Nullable InterpolatorLocaleResolver interpolatorLocaleResolver) {
        this.messageSource = messageSource;
        this.interpolatorLocaleResolver = interpolatorLocaleResolver;
    }

    /**
     *
     * @param messageSource Message Source
     * @deprecated Use {@link #DefaultMessageInterpolator(MessageSource, InterpolatorLocaleResolver)} instead.
     */
    @Deprecated(forRemoval = true, since = "4.9.0")
    public DefaultMessageInterpolator(MessageSource messageSource) {
        this(messageSource, Optional::empty);
    }

    private String interpolate(String template, MessageSource.MessageContext context) {
        return interpolate(template, context, 0);
    }

    private String interpolate(String template, MessageSource.MessageContext context, int depth) {
        ArgumentUtils.requireNonNull("template", template);
        ArgumentUtils.requireNonNull("context", context);

        var messageBuilder = new StringBuilder();
        var variableBuilder = new StringBuilder();
        StringBuilder builder = messageBuilder;
        boolean isVariable = false;
        for (int i = 0; i < template.length(); i++) {
            char c = template.charAt(i);
            if (c == QUOT && i + 1 < template.length()) {
                c = template.charAt(++i);
                if (c == L_BRACE) {
                    builder.append(L_BRACE);
                } else if (c == R_BRACE) {
                    builder.append(R_BRACE);
                } else if (c == DOLL_BRACE) {
                    builder.append(DOLL_BRACE);
                } else if (c == QUOT) {
                    // an escaped backslash is the backslash itself
                    builder.append(QUOT);
                } else {
                    builder.append(QUOT);
                    builder.append(c);
                }
                continue;
            }
            if (c == DOLL_BRACE && !isVariable && i + 1 < template.length() && template.charAt(i + 1) == L_BRACE) {
                // ${name} is an expression of the Jakarta EL syntax, which this interpolator cannot evaluate.
                // A bare variable of it — ${validatedValue} of the built-in constraints — is resolved anyway,
                // so that a message reads the same whether or not an EL implementation is on the class path;
                // anything else is left to the interpolator that can evaluate it.
                int end = expressionEnd(template, i + 2);
                if (end > -1) {
                    String variableName = template.substring(i + 2, end);
                    Object variableValue = resolveVariable(variableName, context, depth);
                    if (variableValue == null) {
                        variableValue = conditional(variableName, context);
                    }
                    if (variableValue == null && context.getVariables().containsKey(variableName)) {
                        // a variable that is null, ${validatedValue} of a null value, renders as EL renders it: empty
                        variableValue = "";
                    }
                    if (variableValue == null) {
                        builder.append(DOLL_BRACE).append(L_BRACE).append(variableName).append(R_BRACE);
                    } else {
                        builder.append(variableText(variableValue));
                    }
                    i = end;
                    continue;
                }
                builder.append(c);
            } else if (c == L_BRACE) {
                if (!isVariable) {
                    isVariable = true;
                    builder = variableBuilder;
                } else {
                    builder.append(c);
                }
            } else if (c == R_BRACE) {
                if (isVariable) {
                    builder = messageBuilder;
                    isVariable = false;
                    String variableName = variableBuilder.toString();
                    variableBuilder.setLength(0);
                    Object variableValue = resolveVariable(variableName, context, depth);
                    if (variableValue == null) {
                        builder.append(L_BRACE).append(variableName).append(R_BRACE);
                    } else {
                        builder.append(variableText(variableValue));
                    }
                } else {
                    builder.append(c);
                }
            } else {
                builder.append(c);
            }
        }
        if (isVariable) {
            // an unbalanced '{' is not a parameter: the text is kept as written
            messageBuilder.append(L_BRACE).append(variableBuilder);
        }
        return messageBuilder.toString();
    }

    /**
     * Evaluates the one form of expression the default messages of the built-in constraints use,
     * {@code ${attribute == true ? 'text' : 'other'}}, so that they read the same without an EL implementation.
     *
     * @param expression The expression
     * @param context The context
     * @return The text, or null if the expression has another form
     */
    @Nullable
    private static String conditional(String expression, MessageSource.MessageContext context) {
        Matcher matcher = CONDITIONAL.matcher(expression);
        if (!matcher.matches()) {
            return null;
        }
        Object value = context.getVariables().get(matcher.group(1));
        if (!(value instanceof Boolean b)) {
            return null;
        }
        return b == Boolean.parseBoolean(matcher.group(2)) ? matcher.group(3) : matcher.group(4);
    }

    private static String variableText(Object value) {
        return MessageAttributes.text(value);
    }

    /**
     * The closing brace of an expression, a brace in a string literal of it aside.
     *
     * @param template The template
     * @param start The offset after the opening brace
     * @return The offset of the closing brace, -1 without one
     */
    private static int expressionEnd(String template, int start) {
        char quote = 0;
        for (int i = start; i < template.length(); i++) {
            char c = template.charAt(i);
            if (quote != 0) {
                if (c == QUOT) {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == R_BRACE) {
                return i;
            }
        }
        return -1;
    }

    @Nullable
    private Object resolveVariable(String variableName, MessageSource.MessageContext context, int depth) {
        // a key of the resource bundles first, then an attribute of the constraint, as section 6.3.1.1 of the
        // specification orders them; the message of a bundle is interpolated by the rules of this interpolator,
        // not by the ones of the message source: a quote stays, an unknown parameter stays a parameter
        String rawMessage = messageSource.getRawMessage(variableName, context).orElse(null);
        if (rawMessage != null) {
            return depth >= MAX_BUNDLE_DEPTH ? rawMessage : interpolate(rawMessage, context, depth + 1);
        }
        return context.getVariables().get(variableName);
    }

    @Override
    public String interpolate(String messageTemplate, Context context) {
        Locale locale = interpolatorLocaleResolver != null
            ? interpolatorLocaleResolver.resolve().orElseGet(Locale::getDefault)
            : Locale.getDefault();
        return interpolate(messageTemplate, context, locale);
    }

    @Override
    public String interpolate(String messageTemplate, Context context, Locale locale) {
        var attributes = new HashMap<>(MessageAttributes.of(context.getConstraintDescriptor()));
        attributes.put("validatedValue", context.getValidatedValue());
        if (context instanceof DefaultMessageInterpolatorContext interpolatorContext) {
            attributes.put("validatedPath", interpolatorContext.getValidatorContext().getCurrentPath());
        }
        return interpolate(messageTemplate, MessageSource.MessageContext.of(locale, attributes));
    }
}
