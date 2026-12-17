package io.github.lizeraes.alb.catalog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitSkillImportTest {
    @Test
    void acceptsHttpsAndBothSshCloneUrlFormats() {
        assertRemote("https://git.example.com/team/skill.git", "https");
        assertRemote("ssh://git@git.example.com:2222/team/skill.git", "ssh");
        assertRemote("git@git.example.com:team/skill.git", "ssh");
        assertRemote("work-git:team/skill.git", "ssh");
    }

    @Test
    void rejectsEmbeddedCredentialsAndUnsupportedTransports() {
        for (String url : new String[] {
                "https://git:secret@git.example.com/team/skill.git",
                "ssh://git:secret@git.example.com/team/skill.git",
                "https://git.example.com/team/skill.git?token=secret",
                "ssh://-oProxyCommand@git.example.com/team/skill.git",
                "file:///tmp/skill.git",
                "ext::command"
        }) {
            assertThrows(IllegalArgumentException.class, () -> GitSkillImport.parseRemote(url));
        }
    }

    @Test
    void reportsActionableErrorsWithoutEchoingGitStderr() {
        String httpsError = GitSkillImport.gitDiagnostic(
                "fatal: could not read Username for 'https://git.example.com': terminal prompts disabled", 128);
        assertTrue(httpsError.contains("select SSH"));
        assertFalse(httpsError.contains("git.example.com"));
        assertTrue(GitSkillImport.gitDiagnostic("git@git.example.com: Permission denied (publickey).", 128)
                .contains("SSH agent"));
        assertTrue(GitSkillImport.gitDiagnostic("Host key verification failed.", 128).contains("fingerprint"));
        assertTrue(GitSkillImport.gitDiagnostic(
                "Connection refused\nfatal: Could not read from remote repository.", 128).contains("port"));
        assertEquals("Git exited with code 128. Check the clone URL, repository access, and ref.",
                GitSkillImport.gitDiagnostic("remote: sensitive value", 128));
    }

    private static void assertRemote(String url, String transport) {
        assertEquals(new GitSkillImport.Remote(url, transport), GitSkillImport.parseRemote(url));
    }
}
