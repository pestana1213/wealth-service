# wealth-service: rules for agents

`./mvnw verify`, which CI runs, and `./mvnw test` both run every check below in the validate phase.

| Rule | Enforced by |
| --- | --- |
| No `var`: declare the type of every local, loop variable, resource and lambda parameter. | Checkstyle `NoVar` (`config/checkstyle/checkstyle.xml`), fails the build with file and line. |
| No wildcard imports, static ones included: import each name the file uses. | Checkstyle `NoWildcardImport` (`config/checkstyle/checkstyle.xml`), fails the build with file and line. `.editorconfig` keeps IntelliJ from writing them. |
