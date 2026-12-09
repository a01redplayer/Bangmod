BANG MOD (Forge 1.20.1)
=======================

HOW TO BUILD (Windows)
1. Install Java 17 (JDK): https://adoptium.net -> Temurin 17 (LTS), Windows .msi.
   During install, turn ON "Set JAVA_HOME variable".
2. Unzip this folder somewhere simple, like your Desktop.
3. Open the folder, click the address bar at the top, type  cmd  and press Enter.
4. In the black window, type:   gradlew build   and press Enter.
   The first build downloads Minecraft + Forge, so it can take 5-15 minutes.
5. When it says BUILD SUCCESSFUL, your mod is at:  build\libs\bangmod-1.0.0.jar

HOW TO INSTALL (Modrinth app)
- Open your Forge 1.20.1 profile, go to Content, and add bangmod-1.0.0.jar
  (or open the profile folder and drop the .jar into the "mods" folder).

HOW TO USE
- Look at a mob and press B. Bang.
- Change the key in Options > Controls > Key Binds > Bang Mod.

TWEAKING
- Range, damage, cooldown and slam force are at the top of:
  src\main\java\com\bangmod\BangAbility.java
  Change a number, save, and run  gradlew build  again.

TESTING WITHOUT MODRINTH
- gradlew runClient   opens a test copy of Minecraft with the mod loaded.
