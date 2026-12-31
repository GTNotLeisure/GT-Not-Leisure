# Singularity Iteration Notice

The flight animation of the multiblock projector (structure segments flying in
and locking into place) is based on the armory flight of Singularity Iteration
by its contributors:

https://github.com/2132937983/Singularity-Iteration
(commit b355c64facb419987698333f72fe5da49872a357)

Singularity Iteration is licensed under the Apache License, Version 2.0. See
`SINGULARITY-ITERATION-APACHE-2.0.txt` for the license text.

## Ported Material

Source code, rewritten from NeoForge 1.21.1 to Forge 1.7.10 and modified (whole
structures in segments instead of armor pieces; flight paths, timing, thrusters
and camera handling adapted):

- `com.science.gtnl.client.structureanimation.StructureFlightAnimation`
  (from `ArmoryFlight`, `ArmoryPieceRenderer` and `ArmoryClientEffects`)

The flight curves and the exhaust particles it uses are part of GTNLLib, which
carries its own notice.

Sound effects, copied unchanged and renamed:

- `assets/sciencenotleisure/sounds/armory/*.ogg`
  (from `assets/mio_icif/sounds/sfx_armory_*.ogg`)
