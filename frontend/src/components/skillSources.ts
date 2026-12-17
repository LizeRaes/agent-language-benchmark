import type { SkillLanguage } from "./useBatchCatalog";

export const modernizationSkillSource = {
  id: "modernization",
  name: "JDK modernization",
  repository: "https://orahub.oci.oraclecorp.com/poonam_bajaj/jdk-modernization-skill.git",
  skillPath: ".agents/skills/java-modernize-to-jdk"
};

function repositoryId(repository?: string) {
  return repository?.replace(/\/+$/, "").replace(/\.git$/, "");
}

export function needsModernizationImport(language?: SkillLanguage) {
  return language?.id === "java" && !language.skills.some((skill) =>
    repositoryId(skill.repository) === repositoryId(modernizationSkillSource.repository)
    || (!skill.repository && skill.skillCommit && skill.skillPath === modernizationSkillSource.skillPath));
}
