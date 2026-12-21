package com.eriksonwilliam.revolvingcredit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.core.DependencyType;

/**
 * O C4 em {@code docs/architecture/c4.md} é escrito à mão; este teste o prende ao
 * código. Os módulos e as setas entre eles têm que ser os do Spring Modulith, os
 * contêineres têm que ser os serviços do {@code docker-compose.yml}, e nenhum
 * componente que não existe (broker, fila, microsserviço) pode aparecer.
 */
class C4DocumentationTests {

    static final Path C4 = Path.of("docs", "architecture", "c4.md");
    private static final Path COMPOSE = Path.of("docker-compose.yml");
    private static final String SHARED = "shared";

    private static final Pattern NODE = Pattern.compile("\\b(mod|ctr)_([a-z][a-z0-9]*)\\b");
    private static final Pattern EVENT_EDGE =
            Pattern.compile("mod_([a-z0-9]+)\\s*-\\.\\s*\"[^\"]*\"\\s*\\.->\\s*mod_([a-z0-9]+)");
    private static final Pattern CALL_EDGE =
            Pattern.compile("mod_([a-z0-9]+)\\s*--\\s*\"[^\"]*\"\\s*-->\\s*mod_([a-z0-9]+)");
    private static final Pattern COMPOSE_SERVICE = Pattern.compile("^  ([a-z][a-z0-9-]*):\\s*$");

    private static final List<String> NONEXISTENT = List.of("kafka", "rabbit", "broker", "sqs", "pulsar",
            "fila", "queue", "microsservi", "microservice", "redis");

    private final ApplicationModules modules = ApplicationModules.of(RevolvingCreditApplication.class);

    private static List<String> mermaidBlocks() throws IOException {
        return mermaidBlocks(C4);
    }

    /** Conteúdo de cada bloco {@code ```mermaid} do arquivo, na ordem. */
    static List<String> mermaidBlocks(Path markdown) throws IOException {
        var blocks = new ArrayList<String>();
        var current = (StringBuilder) null;
        for (var line : Files.readAllLines(markdown, StandardCharsets.UTF_8)) {
            if (current == null && line.strip().equals("```mermaid")) {
                current = new StringBuilder();
            } else if (current != null && line.strip().equals("```")) {
                blocks.add(current.toString());
                current = null;
            } else if (current != null) {
                current.append(line).append('\n');
            }
        }
        return blocks;
    }

    static String containerDiagram() throws IOException {
        return mermaidBlocks().get(1);
    }

    private static Set<String> nodes(String diagram, String prefix) {
        return NODE.matcher(diagram).results()
                .filter(match -> match.group(1).equals(prefix))
                .map(match -> match.group(2))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> edges(Pattern pattern, String diagram) {
        return pattern.matcher(diagram).results()
                .map(match -> match.group(1) + " -> " + match.group(2))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** Setas esperadas a partir das dependências diretas, sem as que vão para o shared. */
    private Set<String> expected(DependencyType type, boolean fromTarget) {
        var edges = new TreeSet<String>();
        for (ApplicationModule module : modules) {
            module.getDirectDependencies(modules, type).uniqueModules()
                    .map(target -> target.getIdentifier().toString())
                    .filter(target -> !target.equals(SHARED))
                    .forEach(target -> edges.add(fromTarget
                            ? target + " -> " + module.getIdentifier()
                            : module.getIdentifier() + " -> " + target));
        }
        return edges;
    }

    @Test
    void temContextoEContaineres() throws IOException {
        assertThat(mermaidBlocks()).hasSize(2);
        assertThat(mermaidBlocks()).allSatisfy(block -> assertThat(block).startsWith("flowchart "));
    }

    @Test
    void modulosDoDiagramaSaoOsModulosReais() throws IOException {
        var reais = modules.stream().map(module -> module.getIdentifier().toString())
                .collect(Collectors.toCollection(TreeSet::new));

        assertThat(nodes(containerDiagram(), "mod")).isEqualTo(reais);
    }

    @Test
    void setasDeEventoSaoOsListenersReais() throws IOException {
        assertThat(edges(EVENT_EDGE, containerDiagram()))
                .isNotEmpty()
                .isEqualTo(expected(DependencyType.EVENT_LISTENER, true));
    }

    @Test
    void setasDeChamadaSaoAsDependenciasDeComponenteReais() throws IOException {
        assertThat(edges(CALL_EDGE, containerDiagram()))
                .isNotEmpty()
                .isEqualTo(expected(DependencyType.USES_COMPONENT, false));
    }

    @Test
    void conteineresSaoOsServicosDoCompose() throws IOException {
        var servicos = new TreeSet<String>();
        var dentroDeServices = false;
        for (var line : Files.readAllLines(COMPOSE, StandardCharsets.UTF_8)) {
            if (!line.startsWith(" ") && !line.isBlank()) {
                dentroDeServices = line.startsWith("services:");
            } else if (dentroDeServices) {
                var match = COMPOSE_SERVICE.matcher(line);
                if (match.matches()) {
                    servicos.add(match.group(1));
                }
            }
        }

        assertThat(servicos).containsExactlyInAnyOrder("app", "jwks", "postgres");
        assertThat(nodes(containerDiagram(), "ctr")).isEqualTo(servicos);
    }

    @Test
    void naoDesenhaComponenteQueNaoExiste() throws IOException {
        assertThat(mermaidBlocks()).allSatisfy(block -> assertThat(block.toLowerCase(Locale.ROOT))
                .doesNotContain(NONEXISTENT.toArray(String[]::new)));
    }
}
