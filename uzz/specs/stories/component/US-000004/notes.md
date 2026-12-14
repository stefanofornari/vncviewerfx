# US-000004 Implementation Notes

## Technical Decisions

### Keysyms for character keys
- **Problem:** SHIFT was ignored: letters stayed lowercase and SHIFT+1 typed `1`.
- **Cause:** the unshifted keysym was sent while SHIFT was down. TigerVNC
  releases SHIFT on its side to produce exactly the keysym it receives.
- **Decision:** send the keysym of the character in `KeyEvent.getText()`. The
  `KeyCode` table is used for non-character keys and when there is no printable
  text (e.g. Ctrl+V).

### Input method text
- **Problem:** in a `JFXPanel` (NetBeans) with IBus, `è é ì ò à ù` were not typed.
- **Cause:** they arrive only as `InputMethodEvent`, with no key event.
- **Decision:** type the committed text as key press and release pairs.

### Keywords
keyboard, shift, keysym, RFB, TigerVNC
