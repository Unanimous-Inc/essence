/*
 * Essence - a bukkit plugin
 * Copyright (C) 2026 Essence contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.config.validation;

import dev.essence.core.config.ConfigProblem;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Reads one config file and reports every node the plugin would otherwise ignore, naming the file, the node and what
 * was expected there.
 *
 * <p>The loaders skip what they cannot read rather than refusing the file, which is the right behaviour for a running
 * server and the wrong one for an operator who cannot see what was skipped: a kit whose {@code items} is a string, a
 * warp with no {@code world}, a {@code worth.yml} entry that is not a number. Those entries keep the plugin up and
 * silently do nothing, so the operator hears about them from a player rather than from the log. A validator is the
 * other half: it never refuses anything either, it only says what a working file has there.</p>
 *
 * <p>A subclass declares the file it reads and the rules that file has to meet; {@link #validate(Path)} supplies the
 * parsing, and {@link #validate(CommentedConfigurationNode)} takes a tree a caller already holds, which is what the
 * tests feed.</p>
 */
public abstract class ConfigValidator {

    private final String file;
    private final List<ConfigProblem> problems = new ArrayList<>();

    /**
     * @param file the config file as the operator sees it in the plugin folder, e.g. {@code kits.yml}
     */
    protected ConfigValidator(final String file) {
        this.file = file;
    }

    /**
     * The config file this validator reads.
     *
     * @return the file name or path, as reported in every problem
     */
    public final String getFile() {
        return this.file;
    }

    /**
     * Reads the file and returns what is wrong with it.
     *
     * <p>A file that will not parse is reported as one problem rather than thrown: an operator with a broken YAML file
     * needs the file named, not a stack trace, and a caller validating a whole folder should keep going.</p>
     *
     * @param path the file to read
     * @return every problem found, in file order; empty when the file is sound
     */
    public final List<ConfigProblem> validate(final Path path) {
        final CommentedConfigurationNode root;
        try {
            root = YamlConfigurationLoader.builder().path(path).build().load();
        } catch (final IOException | RuntimeException ex) {
            this.problems.clear();
            report("(root)", "a YAML file that parses", "an unreadable file (" + ex.getMessage() + ")");
            return Collections.unmodifiableList(new ArrayList<>(this.problems));
        }
        return validate(root);
    }

    /**
     * Checks a tree a caller already holds, which is how a loader can validate the node it just read.
     *
     * @param root the root node of the file
     * @return every problem found; empty when the tree is sound
     */
    public final List<ConfigProblem> validate(final CommentedConfigurationNode root) {
        this.problems.clear();
        check(root);
        return Collections.unmodifiableList(new ArrayList<>(this.problems));
    }

    /**
     * The rules of this file, reporting through {@link #report(String, String, String)}.
     *
     * @param root the root node of the file
     */
    protected abstract void check(CommentedConfigurationNode root);

    /**
     * Records one problem.
     *
     * @param node the dotted node path inside the file
     * @param expected what a working file has at that node
     * @param found what the file has there instead
     */
    protected final void report(final String node, final String expected, final String found) {
        this.problems.add(ConfigProblem.of(new File(this.file), node, expected, found));
    }

    /**
     * The node as a section, reporting it when it is present and is not one.
     *
     * @param path the dotted node path, for the report
     * @param node the node to read
     * @return the node when it is a section, {@code null} when it is absent or is something else
     */
    protected final CommentedConfigurationNode section(final String path, final CommentedConfigurationNode node) {
        if (node.virtual()) {
            return null;
        }
        if (!node.isMap()) {
            report(path, "a section", describe(node));
            return null;
        }
        return node;
    }

    /**
     * The entries of a section, in file order.
     *
     * @param section the section to read
     * @return its entries, or none when it is {@code null}
     */
    protected static Map<Object, ? extends CommentedConfigurationNode> entries(final CommentedConfigurationNode section) {
        if (section == null) {
            return Collections.emptyMap();
        }
        return section.childrenMap();
    }

    /**
     * Requires a value that is text.
     *
     * @param path the dotted node path, for the report
     * @param node the node to read
     * @param expectation what a working file has here
     */
    protected final void expectString(final String path, final CommentedConfigurationNode node, final String expectation) {
        if (node.virtual()) {
            report(path, expectation, "no value");
        } else if (!(node.raw() instanceof String)) {
            report(path, expectation, describe(node));
        }
    }

    /**
     * Requires a value that is a number, of either kind: an integral delay and a fractional price are both read
     * through {@code doubleValue()} by the loaders.
     *
     * @param path the dotted node path, for the report
     * @param node the node to read
     * @param expectation what a working file has here
     */
    protected final void expectNumber(final String path, final CommentedConfigurationNode node, final String expectation) {
        if (node.virtual()) {
            report(path, expectation, "no value");
        } else if (!(node.raw() instanceof Number)) {
            report(path, expectation, describe(node));
        }
    }

    /**
     * Requires a number that is not negative, which is the shape of every range and price in these files.
     *
     * @param path the dotted node path, for the report
     * @param node the node to read
     * @param expectation what a working file has here
     */
    protected final void expectNonNegativeNumber(final String path, final CommentedConfigurationNode node, final String expectation) {
        if (node.virtual()) {
            report(path, expectation, "no value");
        } else if (!(node.raw() instanceof Number)) {
            report(path, expectation, describe(node));
        } else if (((Number) node.raw()).doubleValue() < 0d) {
            report(path, expectation, describe(node) + ", which is below zero");
        }
    }

    /**
     * Requires a whole number of at least one, which is the shape of every count in these files: a count of zero or
     * less is read as a count and then never satisfied.
     *
     * @param path the dotted node path, for the report
     * @param node the node to read
     * @param expectation what a working file has here
     */
    protected final void expectPositiveInteger(final String path, final CommentedConfigurationNode node, final String expectation) {
        if (node.virtual()) {
            report(path, expectation, "no value");
        } else if (!(node.raw() instanceof Number)) {
            report(path, expectation, describe(node));
        } else if (((Number) node.raw()).doubleValue() < 1d) {
            report(path, expectation, describe(node) + ", which is below one");
        } else if (((Number) node.raw()).doubleValue() != Math.rint(((Number) node.raw()).doubleValue())) {
            report(path, expectation, describe(node) + ", which is not a whole number");
        }
    }

    /**
     * Requires a value that is {@code true} or {@code false}.
     *
     * @param path the dotted node path, for the report
     * @param node the node to read
     * @param expectation what a working file has here
     */
    protected final void expectBoolean(final String path, final CommentedConfigurationNode node, final String expectation) {
        if (node.virtual()) {
            report(path, expectation, "no value");
        } else if (!(node.raw() instanceof Boolean)) {
            report(path, expectation, describe(node));
        }
    }

    /**
     * Requires a list of text lines, which is how kits, ban lists and property lists are written.
     *
     * @param path the dotted node path, for the report
     * @param node the node to read
     * @param expectation what a working file has here
     * @return the entries when the node is a list of text, {@code null} when it is not
     */
    protected final List<? extends CommentedConfigurationNode> expectStringList(final String path, final CommentedConfigurationNode node, final String expectation) {
        if (node.virtual()) {
            report(path, expectation, "no value");
            return null;
        }
        if (!node.isList()) {
            report(path, expectation, describe(node));
            return null;
        }
        final List<? extends CommentedConfigurationNode> lines = node.childrenList();
        for (int i = 0; i < lines.size(); i++) {
            final CommentedConfigurationNode line = lines.get(i);
            if (!(line.raw() instanceof String)) {
                report(path + "[" + i + "]", "a line of text", describe(line));
            }
        }
        return lines;
    }

    /**
     * What a node holds, in the words of the report: the type the loader saw and the value it would read.
     *
     * @param node the node to describe
     * @return the description
     */
    protected static String describe(final CommentedConfigurationNode node) {
        if (node.virtual()) {
            return "no value";
        }
        if (node.isMap()) {
            return node.childrenMap().isEmpty() ? "an empty section" : "a section of " + node.childrenMap().size() + " entries";
        }
        if (node.isList()) {
            return node.childrenList().isEmpty() ? "an empty list" : "a list of " + node.childrenList().size() + " entries";
        }
        final Object raw = node.raw();
        if (raw == null) {
            return "no value";
        }
        if (raw instanceof String) {
            return "a string (\"" + raw + "\")";
        }
        if (raw instanceof Number) {
            return "a number (" + raw + ")";
        }
        if (raw instanceof Boolean) {
            return "a boolean (" + raw + ")";
        }
        return "a " + raw.getClass().getSimpleName() + " (" + raw + ")";
    }
}
