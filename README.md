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

Choose an **Input folder** (type it, or **Browse…**) to fill the list from it. The **Output folder** below it is then chosen for you, as a folder named `custom` beside the input folder, and you can change it. Both paths stay visible at the top. **Reload** rescans the input folder without changing the output folder. You can also drop files or folders onto the table, then press **Minify all**, or select some rows and press **Minify selected**. Folders are searched at the top level only, for `.js` and `.css` names containing the suffix (`_dev` by default).

- **Minify all** runs every file in the list, whatever is selected. **Minify selected** runs only the highlighted rows, and is available when at least one row is selected. Click empty space below the list, or press Escape, to select nothing.
- Click a column header to sort. Click **Modified** twice for newest first.
- **Clear all** empties the list and clears both folders.
- **Cancel** stops a run. Files already being processed may still be saved.
- **Open output folder** is available after a run that saved at least one file.
- **Dark mode** switches the theme straight away.

## Saved settings

The app remembers these between runs:

| Setting | When it is saved |
|---|---|
| Dark mode | As soon as you tick the box |
| Suffix, JavaScript level, "Keep JavaScript readable" | When you press Minify, and when you close the window |
| Log file option and its note | When you press Minify, and when you close the window |
| Input folder and output folder | When you press Minify, and when you close the window |
| Files and folders you added (reloaded at startup) | Each time you add some |
| Folder where the Browse dialogs open when no folder is set | When files are added |
| Window size, position and maximized state | When you close the window |

If the output folder is left empty, each file goes to a `custom` folder beside its own folder. The list is rebuilt at startup from the files and folders you added, not saved as it was. Folders are scanned again, so new matching files appear and deleted ones don't. Use **Clear all** to forget everything.

Settings are stored per user by Java, not in the project folder. On Windows they are in the registry. To reset them, run this in PowerShell:

    Remove-Item -Path "HKCU:\Software\JavaSoft\Prefs\jscsssminifier" -Recurse

## Tests

`mvn clean package` also runs the tests. To run only the tests:

    mvn test

## License

MIT. See the `LICENSE` file.

## Troubleshooting

| Problem | Fix |
|---|---|
| `mvn` is not recognized | Add Maven's `bin` folder to `PATH`, then restart VS Code. |
| `release version 21 not supported` | Maven is using an older JDK. Set `JAVA_HOME` to JDK 21 or newer. |
| Imports are underlined in red | Press `Ctrl+Shift+P` and run **Java: Clean Java Language Server Workspace**. |
| Libraries fail to download | Check your internet connection or company proxy (`~/.m2/settings.xml`), then run `mvn -U clean package`. |
