package io.micronaut.validation.visitor

import io.micronaut.inject.ast.Element
import io.micronaut.inject.visitor.VisitorContext
import spock.lang.Specification

import javax.annotation.processing.ProcessingEnvironment

class JavacDeclarationCopiesSpec extends Specification {

    void "the environment a build tool wraps in a field of its own is found"() {
        given:
        ProcessingEnvironment inner = [:] as ProcessingEnvironment
        def wrapper = new Wrapper(inner)

        expect:
        JavacDeclarationCopies.wrapped(wrapper).is(inner)
        JavacDeclarationCopies.wrapped(inner) == null
    }

    void "there are no trees for an environment that is not javac's, wrapped or not"() {
        given:
        ProcessingEnvironment inner = [:] as ProcessingEnvironment

        expect:
        JavacDeclarationCopies.trees(inner) == null
        JavacDeclarationCopies.trees(new Wrapper(inner)) == null
        JavacDeclarationCopies.trees(new Wrapper(new Wrapper(new Wrapper(new Wrapper(new Wrapper(inner)))))) == null
    }

    void "an element javac does not compile may have copies"() {
        given:
        Element element = Mock()
        VisitorContext context = Mock()

        expect:
        JavacDeclarationCopies.copiedToComponent(element, context)
    }

    static class Wrapper implements ProcessingEnvironment {
        @Delegate
        private final ProcessingEnvironment delegate

        Wrapper(ProcessingEnvironment delegate) {
            this.delegate = delegate
        }
    }
}
