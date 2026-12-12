# Third-party notices

ModelForge core has no third-party runtime dependencies. The FULL distribution also includes the CausalQA integration target and a separate PostgreSQL/Kafka acceptance lab. Their embedded components are listed below. The per-artifact `verification/license-inventory.json` in FULL is authoritative for exact packaged versions; shared components can occur at different versions in the two isolated JVMs. JDK and container operating-system licenses are outside these JAR inventories.

Where a component offers alternative licenses, this distribution selects EPL-2.0 for Logback and Jakarta Annotation. No EPL-covered component source is modified. Its original sources are available from the artifact source links below. The Docker transport overlay repackages Apache HTTP components; its complete build recipe is in `docker-transport/pom.xml`.

| Component | Declared license(s) | Source |
| --- | --- | --- |
| at.yawk.lz4:lz4-java:1.15.0 | Apache License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/at/yawk/lz4/lz4-java/1.15.0/lz4-java-1.15.0-sources.jar) |
| ch.qos.logback:logback-classic:1.5.34 | EPL-2.0, LGPL-2.1-only | [Sources](https://repo.maven.apache.org/maven2/ch/qos/logback/logback-classic/1.5.34/logback-classic-1.5.34-sources.jar) |
| ch.qos.logback:logback-core:1.5.34 | EPL-2.0, LGPL-2.1-only | [Sources](https://repo.maven.apache.org/maven2/ch/qos/logback/logback-core/1.5.34/logback-core-1.5.34-sources.jar) |
| com.fasterxml.jackson.core:jackson-annotations:2.21 | The Apache Software License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/fasterxml/jackson/core/jackson-annotations/2.21/jackson-annotations-2.21-sources.jar) |
| com.fasterxml.jackson.core:jackson-core:2.21.9 | The Apache Software License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/fasterxml/jackson/core/jackson-core/2.21.9/jackson-core-2.21.9-sources.jar) |
| com.fasterxml.jackson.core:jackson-databind:2.21.9 | The Apache Software License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/fasterxml/jackson/core/jackson-databind/2.21.9/jackson-databind-2.21.9-sources.jar) |
| com.fasterxml.jackson.datatype:jackson-datatype-jdk8:2.21.4 | The Apache Software License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/fasterxml/jackson/datatype/jackson-datatype-jdk8/2.21.4/jackson-datatype-jdk8-2.21.4-sources.jar) |
| com.fasterxml.jackson.datatype:jackson-datatype-jsr310:2.21.4 | The Apache Software License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/fasterxml/jackson/datatype/jackson-datatype-jsr310/2.21.4/jackson-datatype-jsr310-2.21.4-sources.jar) |
| com.fasterxml.jackson.module:jackson-module-parameter-names:2.21.4 | The Apache Software License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/fasterxml/jackson/module/jackson-module-parameter-names/2.21.4/jackson-module-parameter-names-2.21.4-sources.jar) |
| com.github.docker-java:docker-java-api:3.7.1 | The Apache Software License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/github/docker-java/docker-java-api/3.7.1/docker-java-api-3.7.1-sources.jar) |
| com.github.docker-java:docker-java-transport:3.7.1 | The Apache Software License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/github/docker-java/docker-java-transport/3.7.1/docker-java-transport-3.7.1-sources.jar) |
| com.github.docker-java:docker-java-transport-httpclient5:3.7.1 | The Apache Software License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/github/docker-java/docker-java-transport-httpclient5/3.7.1/docker-java-transport-httpclient5-3.7.1-sources.jar) |
| com.github.docker-java:docker-java-transport-zerodep:3.7.1 | The Apache Software License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/github/docker-java/docker-java-transport-zerodep/3.7.1/docker-java-transport-zerodep-3.7.1-sources.jar) |
| com.google.android:annotations:4.1.1.4 | Apache 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/google/android/annotations/4.1.1.4/annotations-4.1.1.4-sources.jar) |
| com.google.api.grpc:proto-google-common-protos:2.64.1 | Apache-2.0 | [Sources](https://repo.maven.apache.org/maven2/com/google/api/grpc/proto-google-common-protos/2.64.1/proto-google-common-protos-2.64.1-sources.jar) |
| com.google.code.findbugs:jsr305:3.0.2 | The Apache Software License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2-sources.jar) |
| com.google.code.gson:gson:2.13.2 | Apache-2.0 | [Sources](https://repo.maven.apache.org/maven2/com/google/code/gson/gson/2.13.2/gson-2.13.2-sources.jar) |
| com.google.code.gson:gson:2.14.0 | Apache-2.0 | [Sources](https://repo.maven.apache.org/maven2/com/google/code/gson/gson/2.14.0/gson-2.14.0-sources.jar) |
| com.google.errorprone:error_prone_annotations:2.41.0 | Apache 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/google/errorprone/error_prone_annotations/2.41.0/error_prone_annotations-2.41.0-sources.jar) |
| com.google.errorprone:error_prone_annotations:2.50.0 | Apache 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/google/errorprone/error_prone_annotations/2.50.0/error_prone_annotations-2.50.0-sources.jar) |
| com.google.guava:failureaccess:1.0.3 | Apache License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/google/guava/failureaccess/1.0.3/failureaccess-1.0.3-sources.jar) |
| com.google.guava:guava:33.8.0-jre | Apache License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/google/guava/guava/33.8.0-jre/guava-33.8.0-jre-sources.jar) |
| com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava | The Apache Software License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/google/guava/listenablefuture/9999.0-empty-to-avoid-conflict-with-guava/listenablefuture-9999.0-empty-to-avoid-conflict-with-guava-sources.jar) |
| com.google.j2objc:j2objc-annotations:3.1 | Apache License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/com/google/j2objc/j2objc-annotations/3.1/j2objc-annotations-3.1-sources.jar) |
| commons-codec:commons-codec:1.21.0 | Apache-2.0 | [Sources](https://repo.maven.apache.org/maven2/commons-codec/commons-codec/1.21.0/commons-codec-1.21.0-sources.jar) |
| commons-io:commons-io:2.20.0 | Apache-2.0 | [Sources](https://repo.maven.apache.org/maven2/commons-io/commons-io/2.20.0/commons-io-2.20.0-sources.jar) |
| eu.rekawek.toxiproxy:toxiproxy-java:2.1.7 | The Apache License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/eu/rekawek/toxiproxy/toxiproxy-java/2.1.7/toxiproxy-java-2.1.7-sources.jar) |
| io.causalqa:causalqa-application:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-application) |
| io.causalqa:causalqa-causality:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-causality) |
| io.causalqa:causalqa-classification:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-classification) |
| io.causalqa:causalqa-cli:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-cli) |
| io.causalqa:causalqa-core:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-core) |
| io.causalqa:causalqa-diff:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-diff) |
| io.causalqa:causalqa-environment:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-environment) |
| io.causalqa:causalqa-evidence:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-evidence) |
| io.causalqa:causalqa-fixtures:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-fixtures) |
| io.causalqa:causalqa-invariants:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-invariants) |
| io.causalqa:causalqa-minimizer:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-minimizer) |
| io.causalqa:causalqa-observation:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-observation) |
| io.causalqa:causalqa-plans:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-plans) |
| io.causalqa:causalqa-replay:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-replay) |
| io.causalqa:causalqa-scenario:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-scenario) |
| io.causalqa:causalqa-server:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/CausalQA/tree/12d10bab20a72ed58a31c5393ca6290a3f688308/causalqa-server) |
| io.modelforge:docker-transport-secure:3.7.1-mf2 | Apache License, Version 2.0 | [Sources](https://github.com/qa-automation-engineering/modelforge-qa/tree/main/docker-transport) |
| io.modelforge:modelforge-lab:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/modelforge-qa/tree/main/lab) |
| io.modelforge:modelforge-qa:1.0.0 | MIT License | [Sources](https://github.com/qa-automation-engineering/modelforge-qa/tree/main/src) |
| jakarta.annotation:jakarta.annotation-api:2.1.1 | EPL 2.0, GPL2 w/ CPE | [Sources](https://repo.maven.apache.org/maven2/jakarta/annotation/jakarta.annotation-api/2.1.1/jakarta.annotation-api-2.1.1-sources.jar) |
| org.apache.commons:commons-compress:1.28.0 | Apache-2.0 | [Sources](https://repo.maven.apache.org/maven2/org/apache/commons/commons-compress/1.28.0/commons-compress-1.28.0-sources.jar) |
| org.apache.commons:commons-lang3:3.22.0 | Apache-2.0 | [Sources](https://repo.maven.apache.org/maven2/org/apache/commons/commons-lang3/3.22.0/commons-lang3-3.22.0-sources.jar) |
| org.apache.httpcomponents.client5:httpclient5:5.6.3 | Apache License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/org/apache/httpcomponents/client5/httpclient5/5.6.3/httpclient5-5.6.3-sources.jar) |
| org.apache.httpcomponents.core5:httpcore5:5.5.1 | Apache-2.0 | [Sources](https://repo.maven.apache.org/maven2/org/apache/httpcomponents/core5/httpcore5/5.5.1/httpcore5-5.5.1-sources.jar) |
| org.apache.httpcomponents.core5:httpcore5-h2:5.5.1 | Apache-2.0 | [Sources](https://repo.maven.apache.org/maven2/org/apache/httpcomponents/core5/httpcore5-h2/5.5.1/httpcore5-h2-5.5.1-sources.jar) |
| org.apache.logging.log4j:log4j-api:2.26.1 | Apache-2.0 | [Sources](https://repo.maven.apache.org/maven2/org/apache/logging/log4j/log4j-api/2.26.1/log4j-api-2.26.1-sources.jar) |
| org.apache.logging.log4j:log4j-to-slf4j:2.24.3 | Apache-2.0 | [Sources](https://repo.maven.apache.org/maven2/org/apache/logging/log4j/log4j-to-slf4j/2.24.3/log4j-to-slf4j-2.24.3-sources.jar) |
| org.codehaus.mojo:animal-sniffer-annotations:1.27 | MIT license | [Sources](https://repo.maven.apache.org/maven2/org/codehaus/mojo/animal-sniffer-annotations/1.27/animal-sniffer-annotations-1.27-sources.jar) |
| org.rnorth.duct-tape:duct-tape:1.0.8 | MIT | [Sources](https://repo.maven.apache.org/maven2/org/rnorth/duct-tape/duct-tape/1.0.8/duct-tape-1.0.8-sources.jar) |
| org.slf4j:jul-to-slf4j:2.0.18 | MIT | [Sources](https://repo.maven.apache.org/maven2/org/slf4j/jul-to-slf4j/2.0.18/jul-to-slf4j-2.0.18-sources.jar) |
| org.slf4j:slf4j-api:2.0.17 | MIT | [Sources](https://repo.maven.apache.org/maven2/org/slf4j/slf4j-api/2.0.17/slf4j-api-2.0.17-sources.jar) |
| org.slf4j:slf4j-api:2.0.20 | MIT | [Sources](https://repo.maven.apache.org/maven2/org/slf4j/slf4j-api/2.0.20/slf4j-api-2.0.20-sources.jar) |
| org.slf4j:slf4j-simple:2.0.20 | MIT | [Sources](https://repo.maven.apache.org/maven2/org/slf4j/slf4j-simple/2.0.20/slf4j-simple-2.0.20-sources.jar) |
| org.xerial:sqlite-jdbc:3.55.0.0 | The Apache Software License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/org/xerial/sqlite-jdbc/3.55.0.0/sqlite-jdbc-3.55.0.0-sources.jar) |
| org.yaml:snakeyaml:2.4 | Apache License, Version 2.0 | [Sources](https://repo.maven.apache.org/maven2/org/yaml/snakeyaml/2.4/snakeyaml-2.4-sources.jar) |


## Frontend runtime

The pinned CausalQA frontend also bundles React 19.3.1, React DOM 19.3.1 and Scheduler 0.28.0 under the MIT license. Their complete original copyright/license texts are supplied in [licenses/](licenses/). [Frontend license evidence](../verification/frontend-licenses.json) records the pinned upstream commit, package-lock digest, npm package SHA-512 integrity and each license-file SHA-256. Development-only build tooling is outside this runtime inventory. The release acceptance bundle retains the separate NPM production vulnerability report.
