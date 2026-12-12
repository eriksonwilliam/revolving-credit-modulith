package com.eriksonwilliam.revolvingcredit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

/**
 * Os diagramas de módulos em {@code docs/architecture/modulith} são gerados pelo
 * Documenter do Spring Modulith a partir dos módulos reais. Este teste gera de novo
 * numa pasta temporária e compara: módulo novo, dependência nova ou nome alterado
 * sem regenerar o diagrama quebra o build.
 */
class ArchitectureDocumentationTests {

    static final Path COMMITTED = Path.of("docs", "architecture", "modulith");

    /** Com {@code -Darchitecture.docs.write=true} o teste regrava os diagramas commitados. */
    static final String WRITE_PROPERTY = "architecture.docs.write";

    static final String REGENERATE = "mvn test -Dtest=ArchitectureDocumentationTests -D" + WRITE_PROPERTY + "=true";

    private final ApplicationModules modules = ApplicationModules.of(RevolvingCreditApplication.class);

    static Map<String, String> generate(ApplicationModules modules, Path folder) {
        new Documenter(modules, Documenter.Options.defaults().withOutputFolder(folder.toString()))
                .writeModulesAsPlantUml()
                .writeIndividualModulesAsPlantUml();
        return read(folder);
    }

    /**
     * Forma canônica do diagrama: fim de linha LF e cada bloco contíguo de
     * {@code Component(...)} ou {@code Rel(...)} em ordem alfabética. O Documenter
     * emite as relações na ordem em que o ArchUnit entrega as classes, que muda
     * conforme o que já rodou na JVM; para o PlantUML a ordem não tem significado.
     * Relação ou módulo a mais, a menos ou alterado continua aparecendo.
     */
    static String canonical(String diagram) {
        var result = new ArrayList<String>();
        var block = new ArrayList<String>();
        var blockKind = "";
        for (var line : diagram.replace("\r\n", "\n").strip().split("\n", -1)) {
            var kind = line.strip().startsWith("Rel(") ? "Rel"
                    : line.strip().startsWith("Component(") ? "Component" : "";
            if (!kind.equals(blockKind)) {
                block.sort(null);
                result.addAll(block);
                block.clear();
                blockKind = kind;
            }
            if (kind.isEmpty()) {
                result.add(line);
            } else {
                block.add(line);
            }
        }
        block.sort(null);
        result.addAll(block);
        return String.join("\n", result) + "\n";
    }

    /** Conteúdo canônico por nome de arquivo. */
    static Map<String, String> read(Path folder) {
        var files = new TreeMap<String, String>();
        if (!Files.isDirectory(folder)) {
            return files;
        }
        try (var paths = Files.list(folder)) {
            for (var path : paths.filter(p -> p.toString().endsWith(".puml")).toList()) {
                files.put(path.getFileName().toString(), canonical(Files.readString(path, StandardCharsets.UTF_8)));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return files;
    }

    static List<String> differences(Map<String, String> generated, Map<String, String> committed) {
        var differences = new ArrayList<String>();
        var names = new TreeSet<>(generated.keySet());
        names.addAll(committed.keySet());
        for (var name : names) {
            if (!committed.containsKey(name)) {
                differences.add("faltando no repositório: " + name);
            } else if (!generated.containsKey(name)) {
                differences.add("sobrando no repositório (módulo não existe mais?): " + name);
            } else if (!generated.get(name).equals(committed.get(name))) {
                differences.add("desatualizado: " + name);
            }
        }
        return differences;
    }

    private static void overwriteCommitted(Map<String, String> generated) throws IOException {
        Files.createDirectories(COMMITTED);
        for (var stale : read(COMMITTED).keySet()) {
            Files.delete(COMMITTED.resolve(stale));
        }
        for (var file : generated.entrySet()) {
            Files.writeString(COMMITTED.resolve(file.getKey()), file.getValue(), StandardCharsets.UTF_8);
        }
    }

    /** Fica em target para quem investiga a diferença comparar com o commitado. */
    static final Path GENERATED = Path.of("target", "architecture-docs");

    @Test
    void diagramasCommitadosBatemComOsModulosReais() throws IOException {
        var generated = generate(modules, GENERATED);
        if (Boolean.getBoolean(WRITE_PROPERTY)) {
            overwriteCommitted(generated);
        }

        assertThat(differences(generated, read(COMMITTED)))
                .as("Diagramas de módulos desatualizados em %s (gerados agora em %s). Regenere com: %s",
                        COMMITTED, GENERATED, REGENERATE)
                .isEmpty();
    }

    @Test
    void geracaoEhDeterministica(@TempDir Path primeira, @TempDir Path segunda) {
        // Duas análises independentes dos módulos: a ordem do diagrama não pode depender da execução.
        assertThat(generate(ApplicationModules.of(RevolvingCreditApplication.class), primeira))
                .isEqualTo(generate(ApplicationModules.of(RevolvingCreditApplication.class), segunda));
    }

    @Test
    void haUmDiagramaGeralEUmPorModulo() {
        var esperados = new TreeSet<String>();
        esperados.add("components.puml");
        modules.forEach(module -> esperados.add("module-" + module.getIdentifier() + ".puml"));

        assertThat(read(COMMITTED).keySet()).containsExactlyInAnyOrderElementsOf(esperados);
    }

    @Test
    void comparacaoApontaFaltandoSobrandoEDesatualizado() {
        var gerado = Map.of("a.puml", "x\n", "b.puml", "y\n", "c.puml", "z\n");
        var commitado = Map.of("b.puml", "y\n", "c.puml", "velho\n", "d.puml", "w\n");

        assertThat(differences(gerado, commitado)).containsExactly(
                "faltando no repositório: a.puml",
                "desatualizado: c.puml",
                "sobrando no repositório (módulo não existe mais?): d.puml");
        assertThat(read(Path.of("pasta-que-nao-existe"))).isEmpty();
    }

    @Test
    void formaCanonicaOrdenaSoOsBlocosDeComponenteERelacao() {
        var diagrama = "@startuml\r\n  Component(b)\r\n  Component(a)\r\n}\r\nRel(y)\r\nRel(x)\r\n@enduml";

        assertThat(canonical(diagrama))
                .isEqualTo("@startuml\n  Component(a)\n  Component(b)\n}\nRel(x)\nRel(y)\n@enduml\n");
        assertThat(canonical("Rel(b)\nRel(a)")).isEqualTo("Rel(a)\nRel(b)\n");
    }
}
