# Changelog

## Unreleased

### Fixed

- Fixed compatibility with Absolute Kinematics 1.0.1 when it allocates a Sable
  physics sub-level outside the normal assembly path.
- Added safe cleanup for Sable allocations that fail partway through, preventing
  abandoned plot occupancy while keeping uncertain lifecycle state quarantined.
- Prevented delayed chunk load or unload callbacks from overwriting newer Redstone
  Link publication, receiver and controller-binding indexes.

### Known issues

- Rapidly holding use to assemble and disassemble a physics structure can make
  Sable 2.0.6 log `Received a sub-level movement packet for a non-existent
  sub-level`. Testing found no crash or persisted state damage when the message
  stopped with the repeated input; this is an upstream Sable tracking-packet race,
  not a Fieldwork packet path.
