# GimmeFrames

A small Paper 26.2 plugin that hands you item frames.

```
/gimmeframes                    1 item frame
/gimmeframes glow               1 glow item frame
/gmf 64                         64 item frames
/gmf 64 glow                    64 glow item frames
/gmf 4 4                        16 frames, enough for a 4x4 wall
/gmf 4 4 glow Steve             16 glow frames to Steve
```

`/gmf` is an alias of `/gimmeframes` and takes the same arguments.

## Permissions

| Node | Default | Grants |
| --- | --- | --- |
| `gimmeframes.use` | op | The command, on yourself |
| `gimmeframes.other` | op | The trailing `<player>` argument |

Without `gimmeframes.use` the command is hidden from tab-completion entirely.

## Limits

Capped at 2304 frames (one full inventory) and 64 per grid side, with a 2 second
per-player cooldown. Anything that does not fit in the inventory is not given —
nothing is ever dropped on the ground, because dropped stacks are entities and
entities are how a chunk lags out. Command blocks are refused outright.

## Building

```
nix develop
./build.sh              # jar into ./target
./build.sh --install    # and copy it into $PLUGINS_DIR
./build.sh --check      # mvn verify
```

Needs JDK 25, same as the server. Pushes to `main` build the jar in CI; tagging
`v1.0.1` publishes it as a release.
