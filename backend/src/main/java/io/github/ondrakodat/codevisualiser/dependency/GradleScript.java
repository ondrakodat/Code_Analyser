package io.github.ondrakodat.codevisualiser.dependency;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import io.github.ondrakodat.codevisualiser.dependency.BuildModule.Request;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource;
import io.github.ondrakodat.codevisualiser.dependency.GradleTokens.Kind;
import io.github.ondrakodat.codevisualiser.dependency.GradleTokens.Token;

final class GradleScript {

    private static final Pattern PROJECT_PATH = Pattern.compile(":(?:[A-Za-z0-9_.-]+(?::[A-Za-z0-9_.-]+)*)?");
    private static final Pattern PROPERTY = Pattern.compile("\\$([A-Za-z_][A-Za-z0-9_]*)"
            + "|\\$\\{([A-Za-z_][A-Za-z0-9_]*)}");
    private static final Pattern CONFIGURATION = Pattern.compile(
            "(?:[A-Za-z0-9_]*(?:[Ii]mplementation|[Aa]pi|[Cc]ompileOnly|[Rr]untimeOnly|[Aa]nnotationProcessor)"
            + "(?:Api)?|compile|runtime|testCompile|testRuntime|kapt[A-Za-z0-9_]*|ksp[A-Za-z0-9_]+|ksp)");

    private GradleScript() {
    }

    static Build parseBuild(String path, byte[] input) throws IOException {
        List<List<Token>> statements = statements(input);
        Map<String, String> properties = properties(statements);
        List<Request> requests = new ArrayList<>();
        for (List<Token> declaration : statements) {
            if (declaration.size() < 3 || !declaration.getFirst().word("dependencies")
                    || !declaration.get(1).symbol("{") || !declaration.getLast().symbol("}")) {
                continue;
            }
            for (List<Token> dependency : GradleTokens.statements(declaration.subList(2, declaration.size() - 1))) {
                Token name = dependency.getFirst();
                if (name.kind() == Kind.WORD && ManifestValues.name(name.text()) != null
                        && CONFIGURATION.matcher(name.text()).matches()) {
                    requests.add(request(name.text(), argument(withoutBreaks(dependency.subList(1, dependency.size()))),
                            properties));
                }
            }
        }
        return new Build(path, ManifestValues.name(properties.get("group")),
                ManifestValues.version(properties.get("version")), List.copyOf(requests));
    }

    static Settings parseSettings(String path, byte[] input) throws IOException {
        List<List<Token>> statements = statements(input);
        Set<String> includes = new LinkedHashSet<>();
        Map<String, String> projectDirectories = new LinkedHashMap<>();
        for (List<Token> original : statements) {
            List<Token> tokens = withoutBreaks(original);
            if (tokens.getFirst().word("include")) {
                List<Token> arguments = argument(tokens.subList(1, tokens.size()));
                if (literalList(arguments)) {
                    for (int i = 0; i < arguments.size(); i += 2) {
                        Token token = arguments.get(i);
                        String name = projectPath(token.text());
                        if (name != null && !name.equals(":")) {
                            includes.add(name);
                        }
                    }
                }
            } else if (tokens.size() == 10 && tokens.getFirst().word("project") && tokens.get(1).symbol("(")
                    && tokens.get(2).quoted() && tokens.get(3).symbol(")") && tokens.get(4).word(".projectDir")
                    && tokens.get(5).symbol("=") && tokens.get(6).word("file") && tokens.get(7).symbol("(")
                    && tokens.get(8).quoted() && tokens.get(9).symbol(")")) {
                String project = projectPath(tokens.get(2).text());
                String directory = ManifestValues.resolvePath(ManifestValues.directory(path), tokens.get(8).text());
                if (project != null && directory != null) {
                    projectDirectories.put(project, directory);
                }
            }
        }
        return new Settings(path, ManifestValues.name(properties(statements).get("rootProject.name")),
                List.copyOf(includes), Map.copyOf(projectDirectories));
    }

    private static Map<String, String> properties(List<List<Token>> statements) {
        Map<String, String> values = new HashMap<>();
        Set<String> assigned = new HashSet<>();
        for (List<Token> statement : statements) {
            List<Token> tokens = withoutBreaks(statement);
            int start = tokens.getFirst().word("val") || tokens.getFirst().word("var") || tokens.getFirst().word("def")
                    ? 1 : 0;
            if (tokens.size() - start < 3 || tokens.get(start).kind() != Kind.WORD
                    || !tokens.get(start + 1).symbol("=")) {
                continue;
            }
            String name = ManifestValues.name(tokens.get(start).text());
            if (name != null) {
                if (assigned.add(name) && tokens.size() - start == 3 && tokens.get(start + 2).quoted()
                        && ManifestValues.version(tokens.get(start + 2).text()) != null) {
                    values.put(name, tokens.get(start + 2).text());
                } else {
                    values.remove(name);
                }
            }
        }
        return values;
    }

    private static Request request(String configuration, List<Token> tokens, Map<String, String> properties) {
        boolean platform = !tokens.isEmpty()
                && (tokens.getFirst().word("platform") || tokens.getFirst().word("enforcedPlatform"));
        List<Token> value = platform ? argument(tokens.subList(1, tokens.size())) : tokens;
        if (value.size() == 1 && value.getFirst().quoted()) {
            return coordinates(configuration, value.getFirst().text(),
                    value.getFirst().kind() == Kind.DOUBLE_QUOTED ? properties : Map.of(), platform);
        }
        if (!value.isEmpty() && value.getFirst().word("project")) {
            List<Token> project = argument(value.subList(1, value.size()));
            Token path = project.size() == 1 ? project.getFirst() : namedArguments(project).get("path");
            String reference = path != null && path.quoted() ? projectPath(path.text()) : null;
            return new Request(null, null, null, VersionSource.UNKNOWN, configuration, reference, null, platform,
                    null, null);
        }
        if (value.size() == 1 && value.getFirst().kind() == Kind.WORD
                && value.getFirst().text().startsWith("libs.")) {
            String alias = ManifestValues.name(value.getFirst().text().substring(5));
            return new Request(null, null, null, VersionSource.UNKNOWN, configuration, null, alias, platform, null, null);
        }
        Map<String, Token> named = namedArguments(value);
        String version = quoted(named.get("version"));
        return external(configuration, quoted(named.get("group")), quoted(named.get("name")), version,
                Map.of(), platform, quoted(named.get("ext")), quoted(named.get("classifier")));
    }

    static Request coordinates(String configuration, String raw, Map<String, String> properties, boolean platform) {
        String[] extension = raw.split("@", -1);
        String[] parts = extension[0].split(":", -1);
        if (extension.length > 2 || parts.length < 2 || parts.length > 4) {
            return external(configuration, null, null, null, Map.of(), platform, null, null);
        }
        return external(configuration, parts[0], parts[1], parts.length > 2 ? parts[2] : null, properties,
                platform, extension.length == 2 ? extension[1] : null, parts.length == 4 ? parts[3] : null);
    }

    private static Request external(String configuration, String group, String name, String rawVersion,
                                    Map<String, String> properties, boolean platform, String type, String classifier) {
        VersionSource source = VersionSource.DECLARED;
        String version = rawVersion;
        if (rawVersion != null && rawVersion.startsWith("$")) {
            var property = PROPERTY.matcher(rawVersion);
            version = null;
            if (property.matches()) {
                String key = property.group(1) == null ? property.group(2) : property.group(1);
                if (ManifestValues.usableProperty(key)) {
                    version = properties.get(key);
                }
            }
            source = VersionSource.PROPERTY;
        }
        version = ManifestValues.version(version);
        return new Request(ManifestValues.name(group), ManifestValues.name(name), version,
                version == null ? VersionSource.UNKNOWN : source, configuration, null, null, platform,
                ManifestValues.name(type), ManifestValues.name(classifier));
    }

    private static String quoted(Token token) {
        return token != null && token.quoted() ? token.text() : null;
    }

    private static boolean literalList(List<Token> tokens) {
        for (int i = 0; i < tokens.size(); i++) {
            if (i % 2 == 0 ? !tokens.get(i).quoted() : !tokens.get(i).symbol(",")) {
                return false;
            }
        }
        return true;
    }

    private static Map<String, Token> namedArguments(List<Token> tokens) {
        Map<String, Token> values = new HashMap<>();
        for (int i = 0; i + 2 < tokens.size(); i += 4) {
            Token key = tokens.get(i);
            Token separator = tokens.get(i + 1);
            if (key.kind() != Kind.WORD || (!separator.symbol(":") && !separator.symbol("="))
                    || (i + 3 < tokens.size() && !tokens.get(i + 3).symbol(","))) {
                return Map.of();
            }
            values.put(key.text(), tokens.get(i + 2));
        }
        return values;
    }

    private static List<Token> argument(List<Token> tokens) {
        if (tokens.isEmpty()) {
            return tokens;
        }
        if (tokens.getFirst().symbol("(")) {
            int depth = 1;
            for (int i = 1; i < tokens.size(); i++) {
                if (tokens.get(i).symbol("(")) {
                    depth++;
                } else if (tokens.get(i).symbol(")") && --depth == 0) {
                    return tokens.subList(1, i);
                }
            }
            return List.of();
        }
        int end = tokens.size();
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).symbol("{")) {
                end = i;
                break;
            }
        }
        return tokens.subList(0, end);
    }

    private static String projectPath(String value) {
        String path = value.startsWith(":") ? value : ":" + value;
        if (path.length() > 512 || !PROJECT_PATH.matcher(path).matches()
                || path.chars().filter(character -> character == ':').count() > 16) {
            return null;
        }
        for (String part : path.split(":")) {
            if (part.equals(".") || part.equals("..")) {
                return null;
            }
        }
        return path;
    }

    private static List<Token> withoutBreaks(List<Token> tokens) {
        return tokens.stream().filter(token -> token.kind() != Kind.BREAK).toList();
    }

    private static List<List<Token>> statements(byte[] input) throws IOException {
        String source = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(input)).toString();
        return GradleTokens.statements(GradleTokens.read(source));
    }

    record Build(String path, String group, String version, List<Request> dependencies) {
    }

    record Settings(String path, String rootName, List<String> includes, Map<String, String> projectDirectories) {
    }
}
