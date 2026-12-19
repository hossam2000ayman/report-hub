package dev.hossam.reporthub.datasets.domain;

import dev.hossam.reporthub.shared.error.FieldProblem;
import java.util.List;

/** A template definition broke one or more rules; carries every problem with its field path. */
public class InvalidTemplateException extends RuntimeException {

    private final List<FieldProblem> problems;

    public InvalidTemplateException(List<FieldProblem> problems) {
        super("invalid template: " + problems.size() + " problem(s)");
        this.problems = List.copyOf(problems);
    }

    public List<FieldProblem> problems() {
        return problems;
    }
}
