# Actual native Iris terrain source regression inputs

These are unchanged real driver-matching `glShaderSource` submissions from the original four-file Phaze test shaderpack through authentic Iris1.12.3+Minecraft26.3 and the Phaze native adapter, actual active-pack run04, session `session-41204-1798562308377`. They are regression inputs, not an installed shaderpack and not replacements for actual GL evidence.

- `terrain.vert`: capture10/program103 shader105 VERTEX, SHA256 `14a8a7c242314c88ffafa8731a9ece11db3ef62bc43b725fad013e5e0851cf7f` (same native vertex also submitted for cutout).
- `solid.frag`: capture10/program103 shader104 FRAGMENT, SHA256 `c7561e7ec63c3b7d81620d2474fdd20634dbf094c82eacbf83e529082b242ba8`.
- `cutout.frag`: capture20/program133 shader134 FRAGMENT, SHA256 `03696ba2fbc92bf1dc892d0aaff8b0f6e6ff078d0e72a2210e5e1e9708a714ca`.

All three actually compiled and linked in run04. The solid program bound1919 times with correct native Scale3 and actual section-buffer texture, but its unpatched fragment lacked every Phaze world-color declaration. The focused regression preserves this original negative evidence and requires the production pair-aware correction while retaining the original texture/output/discard flow byte-for-byte.

Iris-generated boilerplate remains subject to Iris's original project license; the contributing four-source Phaze probe shaderpack is original test material. No external shaderpack or user shader was fetched. The shader samples contain native-generated identifiers for faithful regression; the actual original shaderpack supplies none of those identifiers.
