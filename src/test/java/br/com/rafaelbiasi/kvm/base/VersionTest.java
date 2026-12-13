package br.com.rafaelbiasi.kvm.base;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Properties;
import org.junit.jupiter.api.Test;

class VersionTest {
    private static Properties of(String versao, String commit, String alterado) {
        Properties p = new Properties();
        p.setProperty("versao", versao);
        p.setProperty("commit", commit);
        p.setProperty("alterado", alterado);
        return p;
    }

    @Test
    void showsTheVersionAndTheCommit() { // RF-146
        Properties p = of("1.0.0", "33f78ce", "false");
        assertEquals("1.0.0", Version.number(p));
        assertEquals("1.0.0 (33f78ce)", Version.full(p));
    }

    @Test
    void warnsWhenBuiltWithUncommittedChanges() { // RF-146
        assertEquals(
                "1.0.0 (33f78ce, com alterações)", Version.full(of("1.0.0", "33f78ce", "true")));
    }

    @Test
    void leavesOutWhatTheBuildDidNotFill() { // RF-146
        Properties outsideGit = of("1.0.0", "${git.commit.id.abbrev}", "${git.dirty}");
        assertEquals("1.0.0", Version.full(outsideGit));

        Properties unfiltered = of("${project.version}", "${git.commit.id.abbrev}", "");
        assertEquals("desconhecida", Version.full(unfiltered));
        assertEquals("desconhecida", Version.full(new Properties()));
    }

    @Test
    void theBuildFillsTheVersion() { // RF-146
        assertFalse(Version.number().contains("$"));
        assertNotEquals("desconhecida", Version.number());
    }
}
