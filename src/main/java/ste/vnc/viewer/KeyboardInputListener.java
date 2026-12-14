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

import java.util.HashMap;
import java.util.Map;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.KeyEvent;

/**
 * Handles keyboard input events and sends them to VNC server.
 */
public class KeyboardInputListener {

    private final VNCService connection;
    private final EventBridge eventBridge;
    private final Map<javafx.scene.input.KeyCode, Integer> downKeySym = new HashMap<>();

    public KeyboardInputListener(VNCService conn, EventBridge bridge) {
        this.connection = conn;
        this.eventBridge = bridge;
    }

    public void onKeyPressed(KeyEvent e) {
        // Prevent the scene/ScrollPane from treating space as a focus traversal
        // or scrolling shortcut when the canvas is acting as a remote desktop.
        if (e.getCode() == javafx.scene.input.KeyCode.SPACE) {
            e.consume();
        }
        final int keysym = keysymFor(e);
        if (keysym == 0) {
            return;
        }

        downKeySym.put(e.getCode(), keysym);

        if (connection != null) {
            connection.keyEvent(keysym, true);
        }

        e.consume();
    }

    /**
     * Returns the keysym to send for a key press, or 0 if there is none.
     *
     * <p>For character keys the keysym must be the one of the character being
     * typed ({@code A}, {@code !}), not the one printed on the key: the VNC
     * server adjusts its own SHIFT state to produce exactly the keysym it
     * receives.</p>
     */
    private int keysymFor(final KeyEvent e) {
        final int keysym = eventBridge.keyCodeToKeysym(e.getCode());
        if (keysym > 0x7E) {
            return keysym; // function, navigation and modifier keys
        }

        final String text = e.getText();
        if (text != null && !text.isEmpty() && !Character.isISOControl(text.codePointAt(0))) {
            return toKeysym(text.codePointAt(0));
        }

        // No usable text, e.g. Ctrl+Shift+V
        if (e.isShiftDown() && keysym >= 'a' && keysym <= 'z') {
            return Character.toUpperCase(keysym);
        }

        return keysym;
    }

    public void onKeyReleased(KeyEvent e) {
        Integer keysym = downKeySym.remove(e.getCode());
        if (keysym == null) {
            return;
        }

        if (connection != null) {
            connection.keyEvent(keysym, false);
        }

        e.consume();
    }

    public void onKeyTyped(KeyEvent e) {
        // KeyPressed/KeyReleased handle most keys. Some platforms or focus
        // configurations only generate KEY_TYPED for certain characters such
        // as space, so we special-case that here.
        String ch = e.getCharacter();
        if (ch == null || ch.isEmpty()) {
            return;
        }

        char c = ch.charAt(0);
        if (c != ' ' || downKeySym.containsKey(javafx.scene.input.KeyCode.SPACE)) {
            return; // KEY_PRESSED has already sent the space
        }

        int keysym = 0x20; // XK_space
        if (connection != null) {
            connection.keyEvent(keysym, true);
            connection.keyEvent(keysym, false);
        }

        e.consume();
    }

    /**
     * Types the text committed by an input method. Some hosts, such as a
     * {@code JFXPanel} with IBus, deliver characters like {@code é} only this
     * way, without any key event.
     */
    public void onInputMethodText(InputMethodEvent e) {
        if (connection != null) {
            e.getCommitted().codePoints()
                .filter(c -> !Character.isISOControl(c))
                .forEach(c -> {
                    connection.keyEvent(toKeysym(c), true);
                    connection.keyEvent(toKeysym(c), false);
                });
        }
        e.consume();
    }

    private static int toKeysym(final int codePoint) {
        return (codePoint <= 0xFF) ? codePoint : 0x01000000 | codePoint; // X11 Unicode keysyms
    }

    /**
     * Release all pressed keys - called when focus is lost
     */
    public void releaseAllKeys() {
        if (connection != null) {
            for (int keysym : downKeySym.values()) {
                connection.keyEvent(keysym, false);
            }
        }
        downKeySym.clear();
    }
}