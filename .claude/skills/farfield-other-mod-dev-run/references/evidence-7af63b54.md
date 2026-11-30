// Test only, never committed: the other mod's Forge jar (SRG names) remapped into the Forge dev run,
// the way the build file already does for the test harness mod.
allprojects { p ->
    if (p.path == ':forge:1.20.1') {
        p.afterEvaluate {
            p.repositories {
                flatDir {
                    name = 'OtherModTest'