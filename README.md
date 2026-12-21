# JS & CSS Minifier

A desktop app that minifies JavaScript and CSS files.

## What you need

1. **JDK 21 or newer**, for example [Eclipse Temurin](https://adoptium.net/).
2. **Apache Maven**, from [maven.apache.org](https://maven.apache.org/download.cgi). Add its `bin` folder to your `PATH`.
3. **VS Code** with the **Extension Pack for Java** (publisher: Microsoft).

Open a new terminal and check both tools:

    java -version
    mvn -version

Both should report Java 21 or newer. If `mvn -version` shows an older Java, point `JAVA_HOME` at your JDK 21 folder and restart VS Code.

## Build and run

1. Choose **File > Open Folder** and pick the folder that contains `pom.xml`.
2. Trust the folder, then wait for the Java project to finish importing. The first import downloads the libraries, so it needs internet access.
3. Choose **Terminal > New Terminal** and run:

        mvn clean package

4. When you see `BUILD SUCCESS`, start the app:

        java -jar target/jscsssminifier-1.0.0.jar

That JAR includes the libraries, so you can copy it to any computer with Java 21 or newer.

## Run or debug from the editor

Open `src/main/java/jscsssminifier/App.java` and click **Run** or **Debug** above the `main` method. Click left of a line number to set a breakpoint.

## Using the app

Drop files or folders onto the table, then press **Minify**. Folders are searched at the top level only, for `.js` and `.css` names containing the suffix (`_dev` by default).

## Troubleshooting

| Problem | Fix |
|---|---|
| `mvn` is not recognized | Add Maven's `bin` folder to `PATH`, then restart VS Code. |
| `release version 21 not supported` | Maven is using an older JDK. Set `JAVA_HOME` to JDK 21 or newer. |
| Imports are underlined in red | Press `Ctrl+Shift+P` and run **Java: Clean Java Language Server Workspace**. |
| Libraries fail to download | Check your internet connection or company proxy (`~/.m2/settings.xml`), then run `mvn -U clean package`. |
