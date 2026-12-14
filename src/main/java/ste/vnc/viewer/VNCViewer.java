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

import javafx.scene.Cursor;
import javafx.scene.ImageCursor;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;

import java.awt.Point;
import java.io.IOException;
import java.net.URI;
import java.util.logging.Logger;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.ScrollPane;
import javafx.util.Duration;

/**
 * A JavaFX Canvas for displaying and interacting with a remote desktop via VNC.
 * <p>
 * This class is designed to be reusable as a pure JavaFX component and can be
 * embedded in your own applications. It exposes {@code public} fields for mouse
 * and keyboard listener assignment, allowing flexible integration.
 * </p>
 * <h3>Usage Example</h3>
 * <pre>{@code
 *   DesktopCanvas canvas = new DesktopCanvas(800, 600);
 *   // Assign listeners as needed, example:
 *   canvas.mouseListener = new MyMouseInputListener(...);
 *   canvas.keyboardListener = new MyKeyboardInputListener(...);
 *   // Add to your JavaFX scene:
 *   root.getChildren().add(canvas);
 * }
 * </pre>
 *
 * See {@link ste.vnc.viewer.demo.VNCViewerFX} for a ready-to-run demo
 * application.
 */
public class VNCViewer extends ScrollPane {

    private final Logger log = Logger.getLogger(getClass().getName());

    public enum ConnectionMode {
        AUTO, MANUAL
    }

    public MouseInputListener mouseListener;
    public KeyboardInputListener keyboardListener;
    public final BooleanProperty connected = new SimpleBooleanProperty(false);

    public final ObjectProperty<URI> uri =
        new SimpleObjectProperty<>(this, "connectionURI", URI.create("vnc://localhost:5900"));

    public final ObjectProperty<Duration> reconnectTimeout =
        new SimpleObjectProperty<>(this, "reconnectTimeout", Duration.seconds(10));

    protected final VNCViewerController controller;

    private ConnectionMode connectionMode = ConnectionMode.MANUAL;

    public VNCViewer() {
        log.finest(() -> "creating a new component");

        FXMLLoader fxmlLoader = new FXMLLoader(getClass().getResource("VNCViewer.fxml"));
        fxmlLoader.setRoot(this);

        focusedProperty().addListener((obs, oldVal, newVal) -> {
            if (!newVal && keyboardListener != null) {
                keyboardListener.releaseAllKeys();
            }
        });

        try {
            fxmlLoader.load();
            // Retrieve the controller instance created by FXMLLoader
            this.controller = fxmlLoader.getController();
        } catch (IOException exception) {
            throw new RuntimeException("Failed to load VNCViewer.fxml", exception);
        }

        controller.screen.setFocusTraversable(true);
        // Hide the local OS pointer over the canvas so only the remote
        // cursor rendered by the server is visible.
        controller.screen.setCursor(Cursor.NONE);
        controller.screen.setOnMousePressed(this::handleMousePressed);
        controller.screen.setOnMouseReleased(this::handleMouseReleased);
        controller.screen.setOnMouseMoved(this::handleMouseMoved);
        controller.screen.setOnMouseDragged(this::handleMouseDragged);
        controller.screen.setOnScroll(this::handleScroll);
        controller.screen.setOnKeyPressed(this::handleKeyPressed);
        controller.screen.setOnKeyReleased(this::handleKeyReleased);
        controller.screen.setOnKeyTyped(this::handleKeyTyped);
        controller.screen.setOnMouseEntered(e -> requestFocus());

        log.finest(() -> "component created");
    }

    public void setConnect(final ConnectionMode connect) {
        this.connectionMode = connect;
    }

    public ConnectionMode getConnect() {
        return connectionMode;
    }

    public void setUri(final String uri) {
        this.uri.set(URI.create(uri));
    }

    public String getUri() {
        return String.valueOf(uri.get());
    }

    public Duration getReconnectTimeout() {
        return reconnectTimeout.get();
    }

    public void setReconnectTimeout(Duration value) {
        if (value == null || value.toSeconds() <= 0) {
            throw new IllegalArgumentException("reconnectTimeout must be > 0");
        }
        reconnectTimeout.set(value);
    }

    public Duration reconnectTimeout() {
        return getReconnectTimeout();
    }

    public void reconnectTimeout(Duration value) {
        setReconnectTimeout(value);
    }

    public ObjectProperty<Duration> reconnectTimeoutProperty() {
        return reconnectTimeout;
    }

    public void remoteCursor(int width, int height, java.awt.Point hotspot,
        int[] data, byte[] mask) {
        if (width <= 0 || height <= 0 || data == null || mask == null) {
            return;
        }

        WritableImage img = new WritableImage(width, height);
        PixelWriter pw = img.getPixelWriter();

        int maskBytesPerRow = (width + 7) / 8;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int byteIndex = y * maskBytesPerRow + x / 8;
                int bit = 7 - x % 8;
                boolean visible = (mask[byteIndex] & (1 << bit)) != 0;
                int argb = visible ? data[y * width + x] : 0x00000000;
                pw.setArgb(x, y, argb);
            }
        }

        double hx = hotspot != null ? hotspot.x : 0;
        double hy = hotspot != null ? hotspot.y : 0;

        controller.screen.setCursor(new ImageCursor(img, hx, hy));
    }

    public void handleMousePressed(javafx.scene.input.MouseEvent e) {
        requestFocus();
        if ((mouseListener != null) && (connected.get())) {
            mouseListener.onMousePressed(e);
        }
    }

    public void handleMouseReleased(javafx.scene.input.MouseEvent e) {
        if ((mouseListener != null) && (connected.get())) {
            mouseListener.onMouseReleased(e);
        }
    }

    public void handleMouseMoved(javafx.scene.input.MouseEvent e) {
        if ((mouseListener != null) && (connected.get())) {
            mouseListener.onMouseMoved(e);
        }
    }

    public void handleMouseDragged(javafx.scene.input.MouseEvent e) {
        if ((mouseListener != null) && (connected.get())) {
            mouseListener.onMouseMoved(e);
        }
    }

    public void handleScroll(javafx.scene.input.ScrollEvent e) {
        if ((mouseListener != null) && (connected.get())) {
            mouseListener.onMouseScroll(e);
        }
    }

    public void handleKeyPressed(javafx.scene.input.KeyEvent e) {
        if ((keyboardListener != null) && (connected.get())) {
            keyboardListener.onKeyPressed(e);
        }
    }

    public void handleKeyReleased(javafx.scene.input.KeyEvent e) {
        if ((keyboardListener != null) && (connected.get())) {
            keyboardListener.onKeyReleased(e);
        }
    }

    public void handleKeyTyped(javafx.scene.input.KeyEvent e) {
        if ((keyboardListener != null) && (connected.get())) {
            keyboardListener.onKeyTyped(e);
        }
    }

    public void handleInputMethodText(javafx.scene.input.InputMethodEvent e) {
        if ((keyboardListener != null) && (connected.get())) {
            keyboardListener.onInputMethodText(e);
        }
    }

    public void start() {
        final URI uri = this.uri.get();
        controller.vnc.connect(uri.getHost(), uri.getPort());
    }

    public void stop() {
        controller.vnc.disconnect();
    }


}
