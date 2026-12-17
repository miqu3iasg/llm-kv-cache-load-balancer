# Maven commands

Reference for the Maven commands and flags used in this project. Always use the wrapper, `./mvnw` (`mvnw.cmd` on Windows), so everyone builds with the same Maven version and no global installation is needed.

Related documents: [Local setup](setup.md), [Testing](testing.md), [Configuration](configuration.md).

## Quick reference

The commands used most often. Export `.env` first for anything that starts the application (see [Local setup](setup.md#environment)).

```bash
./mvnw spring-boot:run                 # run the application
./mvnw test                            # run all tests
./mvnw test -Dtest=ClassName           # run one test class
./mvnw test -Dtest='ClassName#method'  # run one test method
./mvnw clean package                   # clean build, tests and jar
./mvnw clean package -DskipTests       # build the jar without running tests
./mvnw clean                           # delete target/
./mvnw -version                        # Maven and Java versions in use
./mvnw dependency:resolve              # download all dependencies
./mvnw dependency:tree                 # dependency tree
./mvnw versions:display-dependency-updates  # available dependency updates
./mvnw clean package -U                # rebuild, forcing dependency re-check
```

## Build lifecycle

Each phase runs all the phases before it, so a later command includes the earlier ones.

- `./mvnw clean`: deletes `target/`. Use it when the build behaves strangely or to start from scratch.
- `./mvnw compile`: compiles the main sources only.
- `./mvnw test-compile`: also compiles the test sources.
- `./mvnw test`: compiles and runs the tests.
- `./mvnw package`: runs the tests and produces `target/llm-kv-cache-load-balancer-0.0.1-SNAPSHOT.jar`.
- `./mvnw verify`: runs everything up to package, plus any checks bound to later phases. No such checks are configured yet, so it behaves like `package`.
- `./mvnw install`: also copies the jar into your local Maven repository. Not needed for this project, since nothing depends on it.

Combine `clean` with any phase to start fresh:

```bash
./mvnw clean test
./mvnw clean package
```

## Running the application

```bash
./mvnw spring-boot:run
```

This reads `SPRING_PROFILES_ACTIVE` from the exported environment. To override it or other settings for a single run, pass them through the Spring Boot plugin:

```bash
# activate a profile without exporting the variable
./mvnw spring-boot:run -Dspring-boot.run.profiles=local

# pass application arguments, for example another port
./mvnw spring-boot:run -Dspring-boot.run.arguments=--server.port=8081

# pass JVM options
./mvnw spring-boot:run -Dspring-boot.run.jvmArguments="-Xmx512m"
```

To run the built jar instead:

```bash
java -jar target/llm-kv-cache-load-balancer-0.0.1-SNAPSHOT.jar
```

Spring profiles (`local`, `test`, `prod`) are not Maven profiles. The project defines no Maven profiles, so the `-P` flag is not used.

## Running tests

```bash
# everything
./mvnw test

# one class
./mvnw test -Dtest=LlmKvCacheLoadBalancerApplicationTests

# one method (quote the value so the shell keeps the #)
./mvnw test -Dtest='LlmKvCacheLoadBalancerApplicationTests#contextLoads'

# several methods of one class
./mvnw test -Dtest='MyTests#first+second'

# every class matching a pattern
./mvnw test -Dtest='*Tests'

# several classes
./mvnw test -Dtest='FirstTests,SecondTests'
```

- If a pattern matches nothing, Maven fails with an error. Add `-Dsurefire.failIfNoSpecifiedTests=false` to allow it.
- Reports are written to `target/surefire-reports/`.
- Tests ignore `.env` and use the `test` profile. See [Testing](testing.md).

## Skipping tests

Use these for quick local builds only. Run the full `./mvnw clean package` before pushing.

- `-DskipTests`: compiles the tests but does not run them.
- `-Dmaven.test.skip=true`: skips compiling and running the tests.

```bash
./mvnw clean package -DskipTests
```

## Output and diagnostics flags

Add these to any command.

- `-q`: quiet, prints only errors.
- `-e`: prints full stack traces for build errors.
- `-X`: debug output. Very verbose, use it when `-e` is not enough.
- `-ntp`: hides the dependency download progress lines.
- `-B`: batch mode, non-interactive output, for scripts and CI.

```bash
./mvnw test -e
./mvnw test -q
```

## Dependencies

Maven has no separate install step. Dependencies and plugins are declared in `pom.xml` and downloaded automatically into your local repository (`~/.m2`) the first time a command needs them. `./mvnw install` does not install dependencies. It copies this project's jar into `~/.m2`.

Installing:

```bash
# download all project dependencies
./mvnw dependency:resolve

# download dependencies and plugins, so later builds work offline
./mvnw dependency:go-offline
```

- Any build command (`compile`, `test`, `package`) also downloads what is missing, so these two are optional.
- After editing `pom.xml` in your IDE, reload the Maven project so the IDE picks up the change.

Adding a dependency:

- Add it to `<dependencies>` in `pom.xml`. Omit `<version>` for libraries managed by Spring Boot (its starters and many common libraries), and set it for everything else.
- Use `<scope>test</scope>` for libraries only needed by tests.

```xml
<dependency>
    <groupId>group.id</groupId>
    <artifactId>artifact-id</artifactId>
    <version>x.y.z</version>
</dependency>
```

Then confirm it resolves and the build still passes:

```bash
./mvnw clean package
```

Inspecting:

```bash
# full dependency tree
./mvnw dependency:tree

# why a specific library is on the classpath
./mvnw dependency:tree -Dincludes=groupId:artifactId

# declared but unused, and used but undeclared, dependencies
./mvnw dependency:analyze
```

Checking for updates (read-only, nothing is changed):

```bash
./mvnw versions:display-dependency-updates
./mvnw versions:display-plugin-updates
./mvnw versions:display-parent-updates
```

Updating:

- Spring Boot itself: upgrade the `<parent>` version in `pom.xml`. This also updates every library Spring Boot manages, so avoid bumping those one by one.

```bash
./mvnw versions:update-parent
```

- Other dependencies with an explicit `<version>`: edit the version in `pom.xml`, or let Maven do it.

```bash
./mvnw versions:use-latest-releases
```

- The `versions:` goals that change files save a backup as `pom.xml.versionsBackup`. Review the result, then either keep or undo it:

```bash
./mvnw versions:commit   # keep the change and delete the backup
./mvnw versions:revert   # restore the previous pom.xml
```

- After any update, run `./mvnw clean package` and the full test suite before committing.
- The Maven version itself is pinned by the wrapper. To upgrade it, then commit `.mvn/wrapper/maven-wrapper.properties`:

```bash
./mvnw wrapper:wrapper -Dmaven=<version>
```

Resolution flags:

- `-U`: forces Maven to re-check remote repositories for updated or previously failed dependencies.
- `-o`: offline mode, uses only what is already in `~/.m2`. Works only after a successful online build or `dependency:go-offline`.

```bash
./mvnw clean package -U
./mvnw test -o
```

Cleaning the local repository when a dependency is corrupted or stuck:

```bash
# delete this project's dependencies from ~/.m2 and download them again
./mvnw dependency:purge-local-repository
```

To remove a single library by hand, delete its folder under `~/.m2/repository/<group path>/<artifact>` and run the build again.

## Debugging

Debug the application on port `5005` and attach your IDE's remote debugger:

```bash
./mvnw spring-boot:run -Dspring-boot.run.jvmArguments="-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005"
```

Debug a test run. Maven waits for the debugger to attach on port `5005`:

```bash
./mvnw test -Dmaven.surefire.debug -Dtest='ClassName#method'
```

## Inspecting the configuration

```bash
# the effective pom, with everything inherited from Spring Boot resolved
./mvnw help:effective-pom

# Maven profiles currently active (none are defined by the project)
./mvnw help:active-profiles

# details of a plugin and its goals
./mvnw help:describe -Dplugin=spring-boot
```

## Not available yet

- Coverage report: no coverage plugin is configured, so there is no command for it. The domain coverage target in `TASKS.md` requires adding one.
- Separate unit and integration runs: there are no test groups, tags or Failsafe configuration. `./mvnw test` runs everything.
- Formatting and static analysis commands: none are configured.

Document each one here, with its command, when it is added.

## Troubleshooting

- `release version 25 not supported` or `invalid target release: 25`: Maven is using a JDK older than 25. Check `./mvnw -version` and set `JAVA_HOME`, as described in [Local setup](setup.md#installation).
- `Permission denied` when running `./mvnw`: run `chmod +x mvnw`.
- A build fails after changing dependencies or branches: run `./mvnw clean package -U`.
- A dependency fails to download: check network access to Maven Central and proxy settings, then retry with `-U`.
- A dependency keeps failing after a bad download (`.lastUpdated` files in `~/.m2`): run `./mvnw dependency:purge-local-repository`, or delete that library's folder under `~/.m2/repository` and rebuild.
