package com.riffagent.ledger.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Development aid, not part of the deliverable.
 * Lists every account name in the correct output order excluding balance.
 *
 * Sort by Surname, name, accountId:
 * Rahman Zara (acc-0118)
 * Rahman Zara (acc-0343)
 */
public final class NameSorter {

    record Person(String surname, String firstName, String accountId) {
        String render() {
            return surname + " " + firstName + " (" + accountId + ")";
        }
    }

    public static void main(String[] args) throws Exception {
        Path input = Path.of(args.length == 1 ? args[0] : "src/test/resources/test_data.json");

        ObjectMapper mapper = new ObjectMapper();
        List<Person> people = new ArrayList<>();

        try (Stream<String> lines = Files.lines(input, StandardCharsets.UTF_8)) {
            for (String line : (Iterable<String>) lines::iterator) {
                if (line.isBlank()) continue;

                JsonNode node;
                try {
                    node = mapper.readTree(line);
                } catch (Exception e) {
                    System.err.println("skipped unparseable line: " + line);
                    continue;
                }

                if (node == null || !node.isObject()) continue;
                if (!"AccountOpened".equals(node.path("type").asText())) continue;

                people.add(new Person(
                        node.path("surname").asText(),
                        node.path("firstName").asText(),
                        node.path("accountId").asText()));
            }
        }

        people.sort(Comparator.comparing(Person::surname)
                .thenComparing(Person::firstName)
                .thenComparing(Person::accountId));

        people.forEach(p -> System.out.println(p.render()));
        System.err.println("-- " + people.size() + " account(s)");
    }
}