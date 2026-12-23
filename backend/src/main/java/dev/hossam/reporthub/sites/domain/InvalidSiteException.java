package dev.hossam.reporthub.sites.domain;

import dev.hossam.reporthub.shared.error.FieldProblem;
import java.util.List;

/** Site input broke one or more rules; carries every problem with its field. */
public class InvalidSiteException extends RuntimeException {

    private final List<FieldProblem> problems;

    public InvalidSiteException(List<FieldProblem> problems) {
        super("invalid site: " + problems.size() + " problem(s)");
        this.problems = List.copyOf(problems);
    }

    public List<FieldProblem> problems() {
        return problems;
    }
}
