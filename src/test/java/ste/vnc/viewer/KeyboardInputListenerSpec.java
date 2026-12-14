/* Copyright (C) 2026 VNC Viewer Contributors
 *
 * This is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301,
 * USA.
 */
package ste.vnc.viewer;

import static org.assertj.core.api.BDDAssertions.then;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyBoolean;

import java.util.List;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.KeyCode;
import org.mockito.InOrder;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class KeyboardInputListenerSpec {

    private VNCService vnc;
    private EventBridge bridge;
    private KeyboardInputListener listener;

    @BeforeEach
    void setUp() {
        vnc = mock(VNCService.class);
        bridge = new EventBridge();
        listener = new KeyboardInputListener(vnc, bridge);
    }

    // --- EventBridge keyCodeToKeysym ---

    @Test
    @DisplayName("keyCodeToKeysym returns unshifted keysym for letters A-Z")
    void keyCodeToKeysym_returns_unshifted_keysym_for_letters() {
        then(bridge.keyCodeToKeysym(KeyCode.A)).isEqualTo(0x61);
        then(bridge.keyCodeToKeysym(KeyCode.M)).isEqualTo(0x6D);
        then(bridge.keyCodeToKeysym(KeyCode.Z)).isEqualTo(0x7A);
    }

    @Test
    @DisplayName("keyCodeToKeysym returns unshifted keysym for digits 0-9")
    void keyCodeToKeysym_returns_unshifted_keysym_for_digits() {
        then(bridge.keyCodeToKeysym(KeyCode.DIGIT0)).isEqualTo(0x30);
        then(bridge.keyCodeToKeysym(KeyCode.DIGIT5)).isEqualTo(0x35);
        then(bridge.keyCodeToKeysym(KeyCode.DIGIT9)).isEqualTo(0x39);
    }

    @Test
    @DisplayName("keyCodeToKeysym returns 0 for unmapped/undefined keys")
    void keyCodeToKeysym_returns_zero_for_unknown_keys() {
        then(bridge.keyCodeToKeysym(KeyCode.UNDEFINED)).isEqualTo(0);
    }

    // --- KeyboardInputListener key combination handling ---

    @Test
    @DisplayName("onKeyPressed sends key-down even when getText() is empty (e.g. Ctrl+V)")
    void onKeyPressed_sends_key_down_when_text_is_empty() {
        // Simulate Ctrl+V: getText() is empty for KEY_PRESSED when control is held.
        KeyEvent vPressed = new KeyEvent(
            KeyEvent.KEY_PRESSED, "", "", KeyCode.V,
            false, true, false, false
        );

        listener.onKeyPressed(vPressed);

        verify(vnc).keyEvent(0x76, true); // XK_v
    }

    @Test
    @DisplayName("Ctrl+V press/release sequence sends correct ordered key events")
    void ctrl_v_sequence_sends_correct_ordered_key_events() {
        KeyEvent ctrlDown = new KeyEvent(
            KeyEvent.KEY_PRESSED, "", "", KeyCode.CONTROL,
            false, true, false, false
        );
        KeyEvent vDown = new KeyEvent(
            KeyEvent.KEY_PRESSED, "", "", KeyCode.V,
            false, true, false, false
        );
        KeyEvent vUp = new KeyEvent(
            KeyEvent.KEY_RELEASED, "", "", KeyCode.V,
            false, true, false, false
        );
        KeyEvent ctrlUp = new KeyEvent(
            KeyEvent.KEY_RELEASED, "", "", KeyCode.CONTROL,
            false, true, false, false
        );

        listener.onKeyPressed(ctrlDown);
        listener.onKeyPressed(vDown);
        listener.onKeyReleased(vUp);
        listener.onKeyReleased(ctrlUp);

        InOrder order = inOrder(vnc);
        order.verify(vnc).keyEvent(0xFFE3, true);  // Control down
        order.verify(vnc).keyEvent(0x76, true);    // V down
        order.verify(vnc).keyEvent(0x76, false);   // V up
        order.verify(vnc).keyEvent(0xFFE3, false); // Control up
    }

    @Test
    @DisplayName("onKeyReleased ignores release for key that was never pressed")
    void onKeyReleased_ignores_release_for_unpressed_key() {
        KeyEvent orphanRelease = new KeyEvent(
            KeyEvent.KEY_RELEASED, "", "", KeyCode.V,
            false, false, false, false
        );

        listener.onKeyReleased(orphanRelease);

        verify(vnc, never()).keyEvent(anyInt(), anyBoolean());
    }

    @Test
    @DisplayName("releaseAllKeys releases every pressed key")
    void release_all_keys_releases_every_pressed_key() {
        KeyEvent ctrlDown = new KeyEvent(
            KeyEvent.KEY_PRESSED, "", "", KeyCode.CONTROL,
            false, false, false, false
        );
        KeyEvent aDown = new KeyEvent(
            KeyEvent.KEY_PRESSED, "", "", KeyCode.A,
            false, false, false, false
        );

        listener.onKeyPressed(ctrlDown);
        listener.onKeyPressed(aDown);
        listener.releaseAllKeys();

        // HashMap iteration order is not guaranteed; verify both key-up events fired.
        verify(vnc).keyEvent(0xFFE3, true);
        verify(vnc).keyEvent(0x61, true);
        verify(vnc).keyEvent(0x61, false);
        verify(vnc).keyEvent(0xFFE3, false);
    }

    // --- SHIFT handling ---

    @Test
    @DisplayName("shifted characters are sent as the keysym of the typed character")
    void shifted_characters_are_sent_as_the_typed_character() {
        listener.onKeyPressed(pressed(KeyCode.A, "A", true, false));
        listener.onKeyPressed(pressed(KeyCode.DIGIT1, "!", true, false));

        verify(vnc).keyEvent(0x41, true); // XK_A
        verify(vnc).keyEvent(0x21, true); // XK_exclam
    }

    @Test
    @DisplayName("Ctrl+Shift+V sends the uppercase keysym although the text is a control character")
    void ctrl_shift_letter_sends_the_uppercase_keysym() {
        listener.onKeyPressed(pressed(KeyCode.V, "\u0016", true, true));

        verify(vnc).keyEvent(0x56, true); // XK_V
    }

    @Test
    @DisplayName("characters beyond Latin-1 are sent as Unicode keysyms")
    void characters_beyond_latin1_are_sent_as_unicode_keysyms() {
        listener.onKeyPressed(pressed(KeyCode.E, "\u20ac", false, false));

        verify(vnc).keyEvent(0x010020AC, true);
    }

    @Test
    @DisplayName("releasing SHIFT before the key still releases the keysym that was pressed")
    void release_uses_the_keysym_sent_on_press() {
        listener.onKeyPressed(pressed(KeyCode.A, "A", true, false));
        listener.onKeyReleased(new KeyEvent(
            KeyEvent.KEY_RELEASED, "", "a", KeyCode.A,
            false, false, false, false
        ));

        verify(vnc).keyEvent(0x41, false);
    }

    // --- SPACE handling ---

    @Test
    @DisplayName("a space generating both KEY_PRESSED and KEY_TYPED is sent once")
    void space_pressed_and_typed_is_sent_once() {
        listener.onKeyPressed(pressed(KeyCode.SPACE, " ", false, false));
        listener.onKeyTyped(typed(" "));

        verify(vnc).keyEvent(0x20, true);
    }

    @Test
    @DisplayName("a space generating only KEY_TYPED is still sent")
    void space_only_typed_is_sent() {
        listener.onKeyTyped(typed(" "));

        verify(vnc).keyEvent(0x20, true);
        verify(vnc).keyEvent(0x20, false);
    }

    // --- input method text ---

    @Test
    @DisplayName("text committed by an input method is typed on the server")
    void input_method_text_is_typed() {
        listener.onInputMethodText(committed("\u00e8\u20ac"));

        final InOrder order = inOrder(vnc);
        order.verify(vnc).keyEvent(0xE8, true);
        order.verify(vnc).keyEvent(0xE8, false);
        order.verify(vnc).keyEvent(0x010020AC, true);
        order.verify(vnc).keyEvent(0x010020AC, false);
        order.verifyNoMoreInteractions();
    }

    @Test
    @DisplayName("text still being composed is not sent")
    void composing_text_is_not_sent() {
        listener.onInputMethodText(committed(""));

        verify(vnc, never()).keyEvent(anyInt(), anyBoolean());
    }

    private static InputMethodEvent committed(String text) {
        return new InputMethodEvent(
            InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, List.of(), text, 0
        );
    }

    private static KeyEvent typed(String character) {
        return new KeyEvent(
            KeyEvent.KEY_TYPED, character, "", KeyCode.UNDEFINED,
            false, false, false, false
        );
    }

    private static KeyEvent pressed(KeyCode code, String text, boolean shift, boolean control) {
        return new KeyEvent(
            KeyEvent.KEY_PRESSED, "", text, code,
            shift, control, false, false
        );
    }
}
