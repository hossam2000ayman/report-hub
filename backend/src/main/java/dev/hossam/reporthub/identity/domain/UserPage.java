package dev.hossam.reporthub.identity.domain;

import java.util.List;

/** One page of users plus the total count (api-conventions paging). */
public record UserPage(List<User> items, long totalItems) {

    public UserPage {
        items = List.copyOf(items);
    }
}
