package com.eriksonwilliam.revolvingcredit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.core.DependencyType;

/**
 * O README e os demais {@code .md} são escritos à mão; este teste os prende ao
 * repositório e ao código: links internos e âncoras resolvem, a tabela de ADRs
 * lista exatamente os arquivos de {@code docs/adr}, o catálogo de eventos é o dos
 * listeners reais e o diagrama do README é o mesmo do C4.
 */
class ReadmeDocumentationTests {

    private static final Path README = Path.of("README.md");
    private static final Path ADRS = Path.of("docs", "adr");

    private static final Pattern LINK = Pattern.compile("\\[[^\\]]*\\]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)");
    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.*?)\\s*#*\\s*$");
    private static final Pattern INLINE_LINK = Pattern.compile("\\[([^\\]]*)\\]\\([^)]*\\)");
    private static final Pattern INLINE_CODE = Pattern.compile("`[^`]*`");
    private static final Pattern BACKTICKED = Pattern.compile("`([^`]+)`");
    private static final Pattern ADR_LINK = Pattern.compile("\\[(ADR-\\d{3})\\]\\(docs/adr/(ADR-\\d{3}-[^)]+\\.md)\\)");

    private final ApplicationModules modules = ApplicationModules.of(RevolvingCreditApplication.class);

    // ---------- leitura de Markdown

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Linhas fora de blocos de código cercados, onde link e título têm efeito. */
    static List<String> prose(String markdown) {
        var lines = new ArrayList<String>();
        var inFence = false;
        for (var line : markdown.split("\n", -1)) {
            if (line.strip().startsWith("```")) {
                inFence = !inFence;
            } else if (!inFence) {
                lines.add(line);
            }
        }
        return lines;
    }

    /**
     * Âncora que o GitHub gera para um título: minúsculas, letras (acentuadas
     * inclusive), dígitos, {@code -} e {@code _} ficam, espaço vira {@code -} e o
     * resto (pontuação, crase, travessão) sai.
     */
    static String slug(String heading) {
        var text = INLINE_LINK.matcher(heading).replaceAll("$1").toLowerCase(Locale.ROOT);
        var slug = new StringBuilder();
        text.codePoints().forEach(codePoint -> {
            var type = Character.getType(codePoint);
            if (Character.isLetterOrDigit(codePoint) || type == Character.NON_SPACING_MARK
                    || type == Character.COMBINING_SPACING_MARK || codePoint == '-' || codePoint == '_') {
                slug.appendCodePoint(codePoint);
            } else if (codePoint == ' ') {
                slug.append('-');
            }
        });
        return slug.toString();
    }

    /** Âncoras de todos os títulos, com o sufixo {@code -1}, {@code -2} que o GitHub dá aos repetidos. */
    static Set<String> anchors(String markdown) {
        var anchors = new TreeSet<String>();
        var seen = new HashMap<String, Integer>();
        for (var line : prose(markdown)) {
            var match = HEADING.matcher(line);
            if (match.matches()) {
                var base = slug(match.group(2));
                var count = seen.merge(base, 1, Integer::sum);
                anchors.add(count == 1 ? base : base + "-" + (count - 1));
            }
        }
        return anchors;
    }

    static List<Path> markdownFiles() throws IOException {
        try (var paths = Files.walk(Path.of("."))) {
            return paths.filter(path -> path.toString().endsWith(".md"))
                    .filter(path -> {
                        for (var segment : Path.of(".").relativize(path)) {
                            var name = segment.toString();
                            if (name.equals("target") || name.equals("node_modules")
                                    || (name.startsWith(".") && !name.equals(".github"))) {
                                return false;
                            }
                        }
                        return true;
                    })
                    .sorted().toList();
        }
    }

    /** Links quebrados de um arquivo: destino inexistente ou âncora sem título correspondente. */
    static List<String> brokenLinks(Path file) {
        var broken = new ArrayList<String>();
        for (var line : prose(read(file))) {
            var match = LINK.matcher(INLINE_CODE.matcher(line).replaceAll(""));
            while (match.find()) {
                var target = match.group(1);
                if (target.matches("^[a-z][a-z0-9+.-]*:.*")) {
                    continue;
                }
                var hash = target.indexOf('#');
                var pathPart = hash < 0 ? target : target.substring(0, hash);
                var anchor = hash < 0 ? null : target.substring(hash + 1);
                var destination = pathPart.isEmpty() ? file : file.getParent().resolve(pathPart).normalize();
                if (!Files.exists(destination)) {
                    broken.add(file + " -> " + target + " (arquivo inexistente)");
                } else if (anchor != null && !anchors(read(destination)).contains(anchor)) {
                    broken.add(file + " -> " + target + " (âncora inexistente)");
                }
            }
        }
        return broken;
    }

    // ---------- links

    @Test
    void linksInternosEAncorasDeTodoMarkdownResolvem() throws IOException {
        var files = markdownFiles();
        assertThat(files).contains(Path.of(".").resolve(README), Path.of(".").resolve(ADRS)
                .resolve("ADR-005-billing-como-primeiro-candidato-a-servico.md"));

        assertThat(files.stream().flatMap(file -> brokenLinks(file).stream())).isEmpty();
    }

    @Test
    void slugSegueARegraDoGithubComAcentos() {
        assertThat(slug("Limitações conhecidas")).isEqualTo("limitações-conhecidas");
        assertThat(slug("Módulo `billing`")).isEqualTo("módulo-billing");
        assertThat(slug("ADR-003 — Um PostgreSQL, com fronteira")).isEqualTo("adr-003--um-postgresql-com-fronteira");
        assertThat(slug("Tese: monólito modular com limites verificados"))
                .isEqualTo("tese-monólito-modular-com-limites-verificados");
        assertThat(slug("Veja [o ADR](docs/adr/x.md) e_isto")).isEqualTo("veja-o-adr-e_isto");
        assertThat(anchors("# A\n## A\n```\n# fora\n```\n## A")).containsExactlyInAnyOrder("a", "a-1", "a-2");
    }

    @Test
    void linkQuebradoEAncoraInexistenteSaoApontados(@org.junit.jupiter.api.io.TempDir Path pasta)
            throws IOException {
        var outro = pasta.resolve("outro.md");
        Files.writeString(outro, "# Título Único\n");
        var arquivo = pasta.resolve("doc.md");
        Files.writeString(arquivo, String.join("\n",
                "# Começo",
                "[ok](outro.md#título-único) [externo](https://example.com) [mesmo](#começo)",
                "[some](sumiu.md) [ancora](outro.md#outra) `[em código](nada.md)`",
                "```",
                "[em bloco](nada.md)",
                "```"));

        assertThat(brokenLinks(arquivo)).containsExactly(
                arquivo + " -> sumiu.md (arquivo inexistente)",
                arquivo + " -> outro.md#outra (âncora inexistente)");
    }

    // ---------- README

    @Test
    void resumoEmInglesVemAntesDeTudo() {
        var headings = prose(read(README)).stream().filter(line -> line.startsWith("## ")).toList();

        assertThat(headings.getFirst()).isEqualTo("## Summary");
    }

    @Test
    void tabelaDeAdrsListaExatamenteOsArquivosDeDocsAdr() throws IOException {
        // Só as linhas da tabela: o README também cita ADRs no texto corrido.
        Map<String, String> noReadme = new TreeMap<>();
        secao(read(README), "## Decisões de arquitetura (ADRs)").stream()
                .filter(line -> line.startsWith("| ["))
                .forEach(line -> ADR_LINK.matcher(line).results()
                        .forEach(match -> noReadme.put(match.group(2), match.group(1))));
        Set<String> arquivos;
        try (var paths = Files.list(ADRS)) {
            arquivos = paths.map(path -> path.getFileName().toString())
                    .filter(name -> name.matches("ADR-\\d{3}-.*\\.md"))
                    .collect(Collectors.toCollection(TreeSet::new));
        }

        assertThat(noReadme.keySet()).isEqualTo(arquivos);
        assertThat(noReadme).allSatisfy((arquivo, rotulo) -> assertThat(arquivo).startsWith(rotulo + "-"));
    }

    /** Linhas de prosa de uma seção de nível 2, até a próxima. */
    static List<String> secao(String markdown, String titulo) {
        var linhas = new ArrayList<String>();
        var naSecao = false;
        for (var line : prose(markdown)) {
            if (line.startsWith("## ")) {
                naSecao = line.equals(titulo);
            } else if (naSecao) {
                linhas.add(line);
            }
        }
        return linhas;
    }

    /** Linhas da tabela "Catálogo de eventos": evento, produtor, consumidores ordenados e versão. */
    private static Map<String, String> catalogoDoReadme() {
        var catalogo = new TreeMap<String, String>();
        for (var line : secao(read(README), "## Catálogo de eventos")) {
            if (line.startsWith("| `")) {
                var celulas = line.split("\\|");
                var evento = BACKTICKED.matcher(celulas[1]).results().map(m -> m.group(1)).findFirst().orElseThrow();
                var produtor = BACKTICKED.matcher(celulas[2]).results().map(m -> m.group(1)).findFirst().orElseThrow();
                var consumidores = BACKTICKED.matcher(celulas[3]).results().map(m -> m.group(1))
                        .sorted().collect(Collectors.joining(","));
                catalogo.put(evento, produtor + " -> " + consumidores + " v" + celulas[4].strip());
            }
        }
        return catalogo;
    }

    /** O mesmo catálogo a partir dos listeners reais e da versão declarada em cada evento. */
    private Map<String, String> catalogoDoCodigo() throws ReflectiveOperationException {
        var consumidores = new TreeMap<String, TreeSet<String>>();
        var produtores = new HashMap<String, String>();
        var tipos = new HashMap<String, String>();
        for (var module : modules) {
            for (var dependencia : module.getDirectDependencies(modules, DependencyType.EVENT_LISTENER)
                    .stream().toList()) {
                var evento = dependencia.getTargetType();
                consumidores.computeIfAbsent(evento.getSimpleName(), chave -> new TreeSet<>())
                        .add(module.getIdentifier().toString());
                produtores.put(evento.getSimpleName(), dependencia.getTargetModule().getIdentifier().toString());
                tipos.put(evento.getSimpleName(), evento.getName());
            }
        }
        var catalogo = new TreeMap<String, String>();
        for (var entrada : consumidores.entrySet()) {
            var versao = Class.forName(tipos.get(entrada.getKey())).getField("CURRENT_VERSION").getInt(null);
            catalogo.put(entrada.getKey(), produtores.get(entrada.getKey()) + " -> "
                    + String.join(",", entrada.getValue()) + " v" + versao);
        }
        return catalogo;
    }

    @Test
    void catalogoDeEventosEhODosListenersReais() throws ReflectiveOperationException {
        assertThat(catalogoDoReadme()).isNotEmpty().isEqualTo(catalogoDoCodigo());
    }

    @Test
    void diagramaDoReadmeEhODeConteineresDoC4() throws IOException {
        assertThat(C4DocumentationTests.mermaidBlocks(README))
                .containsExactly(C4DocumentationTests.containerDiagram());
    }
}
