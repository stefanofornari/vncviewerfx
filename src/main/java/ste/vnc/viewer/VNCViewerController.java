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

import java.net.URI;
import java.util.logging.Logger;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.KeyEvent;
import javafx.util.Duration;

public class VNCViewerController {

    final Logger log = Logger.getLogger(getClass().getName());

    // Last clipboard contents that originated from the server, used to
    // avoid echoing clipboard updates straight back to the server.
    private volatile String lastClipboardFromServer = "";

    // Last clipboard contents we actually sent to the server from the
    // local system clipboard.
    private volatile String lastClipboardSent = "";

    @FXML
    public ImageView screen;

    @FXML
    public DisconnectionPane disconnectionPane;

    @FXML
    public VNCViewer viewer;

    protected VNCService vnc;


    @FXML
    public void initialize() {
        log.finest(() -> "initializing the controller");

        vnc = newVNCService();

        screen.imageProperty().bind(vnc.image);

        final EventBridge eventBridge = new EventBridge();

        viewer.mouseListener = new MouseInputListener(vnc, eventBridge);
        viewer.keyboardListener = new KeyboardInputListener(vnc, eventBridge);

        vnc.clipboard.addListener((o, ov, nv) -> {
            log.finest("received clipboard content from %s: %s".formatted(o, nv));
            setServerClipboardText(nv);
        });

        // Start clipboard synchronization on the JavaFX application thread:
        // poll the local clipboard periodically and push changes to the
        // server as ClientCutText messages.
        Timeline clipboardTimeline = new Timeline(
            new KeyFrame(Duration.millis(500), ev -> {
                if (vnc == null || !vnc.connected.get()) {
                    return;
                }

                try {
                    String current = getClipboard();
                    if (current == null) {
                        current = "";
                    }

                    // Skip if unchanged or if this value just came from the server.
                    if (!current.equals(lastClipboardSent)
                        && !current.equals(lastClipboardFromServer)) {
                        lastClipboardSent = current;

                        String toSend = current;

                        log.finest("Sending ClientCutText, length=" + toSend.length());
                        vnc.writeClientCutText(toSend, toSend.length());
                    }
                } catch (Exception ex) {
                    log.info("Clipboard sync failed: " + ex.toString());
                }
            })
        );
        clipboardTimeline.setCycleCount(Timeline.INDEFINITE);
        clipboardTimeline.setDelay(Duration.millis(500));
        clipboardTimeline.play();

        //
        // TODO - resizale should depend on a component property; see US-000018
        //
        // Set up scroll pane viewport bounds listener for desktop resize debouncing
        // events to avoid useless traffic...
        //
        /*
        PauseTransition resizeDebouncer = new PauseTransition(Duration.millis(300));
        resizeDebouncer.setOnFinished(event -> {
            Bounds bounds = viewer.getViewportBounds();
            int w = (int) bounds.getWidth();
            int h = (int) bounds.getHeight();

            vnc.requestDesktopSize(w, h);
        });
        viewer.viewportBoundsProperty().addListener((o, was, is) -> {
            if (vnc != null && vnc.connected.get() && is != null) {
                int w = (int)is.getWidth();
                int h = (int)is.getHeight();
                if (w != (int)was.getWidth() || h != (int)was.getHeight()) {
                    resizeDebouncer.playFromStart();
                }
            }
            disconnectionPane.setPrefSize(is.getWidth(), is.getHeight());
        });
        */
        viewer.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            // Do NOT call requestFocus() here: it can trigger a transient
            // focus-lost event that calls releaseAllKeys(), prematurely
            // releasing modifier keys (e.g. Shift) before the modified key
            // reaches the server. Focus is already requested on mouseEntered.
            viewer.handleKeyPressed(e);
            e.consume();
        });
        viewer.addEventFilter(KeyEvent.KEY_RELEASED, e -> {
            viewer.handleKeyReleased(e);
            e.consume();
        });
        viewer.addEventFilter(KeyEvent.KEY_TYPED, e -> {
            viewer.handleKeyTyped(e);
            e.consume();
        });
        viewer.addEventFilter(InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, e -> {
            viewer.handleInputMethodText(e);
            e.consume();
        });

        viewer.connected.bind(vnc.connected);

        // fitToWidth/fitToHeight are false so the connected desktop image
        // shows at its native resolution and scrolls rather than stretches.
        // But that also means the ScrollPane's content StackPane is always
        // sized from its children's own preferred sizes, never from the
        // actual viewport — which collapses the disconnection overlay down
        // to fit just its retry dialog. There's no image resolution to
        // preserve while there's no image, so fill the viewport in that case.
        viewer.fitToWidthProperty().bind(vnc.connected.not());
        viewer.fitToHeightProperty().bind(vnc.connected.not());

        disconnectionPane.visibleProperty().bind(viewer.connected.not());
        disconnectionPane.managedProperty().bind(disconnectionPane.visibleProperty());
        disconnectionPane.onRetry(this::connect);
        disconnectionPane.setReconnectTimeout(viewer.getReconnectTimeout());
        viewer.reconnectTimeoutProperty().addListener((o, oldVal, newVal) ->
            disconnectionPane.setReconnectTimeout(newVal));

        screen.visibleProperty().bind(viewer.connected);
        screen.managedProperty().bind(screen.visibleProperty());

        //
        // cleanup when the component is removed from the scene
        //
        viewer.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                log.info("closing vnc connection");
                if (vnc != null) {
                    vnc.close();
                }
            }
        });

        //
        // Optionally start the connection.
        // This goes into a runLater() section to defer execution until after
        // the outer FXML parsing is finished and all setters have been invoked.
        // This is needed because given an outer FXML that includes VNCViewer as
        //
        // <VNCViewer fx:id="viewer" connect="AUTO"></VNCViewer>
        //
        // VNCViewer's controller initialize() is called BEFORE connect is set.
        //
        Platform.runLater(() -> {
            if (viewer.getConnect() == VNCViewer.ConnectionMode.AUTO) {
                connect();
            }
        });

        log.finest(() -> "controller initialized");
    }

    public void setServerClipboardText(String text) {
        if (text == null) {
            text = "";
        }
        lastClipboardFromServer = text;

        final String clipText = text;
        Platform.runLater(() -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(clipText);
            Clipboard.getSystemClipboard().setContent(content);
        });
    }

    public String getClipboard() {
        Clipboard cb = Clipboard.getSystemClipboard();
        if (cb != null && cb.hasString()) {
            return cb.getString();
        }
        return "";
    }

    public void connect() {
        final URI uri = viewer.uri.get();
        vnc.connect(uri.getHost(), uri.getPort());
    }

    protected VNCService newVNCService() {
        return new VNCService();
    }

}