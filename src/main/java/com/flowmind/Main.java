package com.flowmind;

import com.flowmind.ui.DashboardController;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.util.Objects;

/**
 * Entry point for the FLOWMIND Smart Drainage Monitoring Dashboard.
 */
public class Main extends Application {

    private DashboardController controller;

    @Override
    public void start(Stage primaryStage) {
        controller = new DashboardController();
        Scene scene = new Scene(controller.createView(), 1320, 860);

        String css = Objects.requireNonNull(
                getClass().getResource("/com/flowmind/ui/Dashboard.css"),
                "Dashboard.css stylesheet not found"
        ).toExternalForm();
        scene.getStylesheets().add(css);

        primaryStage.setTitle("FLOWMIND — Smart Drainage Monitoring Dashboard");
        primaryStage.setMinWidth(1060);
        primaryStage.setMinHeight(720);
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    @Override
    public void stop() {
        if (controller != null) {
            controller.shutdown();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
