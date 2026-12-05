package com.adib.fintrack.service;

import com.adib.fintrack.repository.CategoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Creates the starter categories of a new account. Every row is inserted with "ON CONFLICT DO NOTHING",
 * so calling this twice, or after the user already created a category with the same name, never fails
 * and never produces duplicates.
 */
@Service
@RequiredArgsConstructor
public class DefaultCategoryService {

    // Same image host and format the frontend emoji picker stores (emoji-picker-react, Apple style, 64 px)
    private static final String ICON_BASE = "https://cdn.jsdelivr.net/npm/emoji-datasource-apple/img/apple/64/";

    // type is stored the way CategoryService normalises it: lower case
    private record Starter(String name, String type, String emojiCode) {
    }

    private static final List<Starter> STARTERS = List.of(
            new Starter("Salary", "income", "1f4bc"),
            new Starter("Freelance", "income", "1f4bb"),
            new Starter("Business", "income", "1f3e2"),
            new Starter("Gift", "income", "1f381"),
            new Starter("Other", "income", "1f4b0"),

            new Starter("Food", "expense", "1f354"),
            new Starter("Transport", "expense", "1f68c"),
            new Starter("Rent", "expense", "1f3e0"),
            new Starter("Bills", "expense", "1f4a1"),
            new Starter("Shopping", "expense", "1f6d2"),
            new Starter("Health", "expense", "1f3e5"),
            new Starter("Education", "expense", "1f393"),
            new Starter("Entertainment", "expense", "1f3ac"),
            new Starter("Other", "expense", "1f4e6")
    );

    private final CategoryRepository categoryRepository;

    // Returns how many categories were really added; joins the caller's transaction when there is one
    @Transactional
    public int createFor(Long profileId) {
        int created = 0;
        for (Starter starter : STARTERS) {
            created += categoryRepository.insertIfAbsent(
                    profileId, starter.name(), starter.type(), ICON_BASE + starter.emojiCode() + ".png");
        }
        return created;
    }
}