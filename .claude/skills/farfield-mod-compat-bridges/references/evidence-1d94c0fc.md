Since Farfield 1.3.0 (ADR-181). One call, at client setup:

```java
FarfieldClientApi.requestGameDepth("mymod");
```

Once the level is drawn, Farfield writes its LODs' depth into the game's own
depth buffer, in the game's depth range, where the game drew nothing nearer.