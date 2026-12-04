package com.flowmind.ui;

import com.flowmind.model.BlockageStatus;
import com.flowmind.model.SensorData;
import com.flowmind.service.BlockageDetector;
import com.flowmind.service.SerialCommunication;
import com.flowmind.service.SimulationService;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Main JavaFX controller building and coordinating the FLOWMIND industrial dashboard.
 */
public class DashboardController {

    private static final int MAX_CHART_POINTS = 60;
    private static final int MAX_LOG_ENTRIES = 50;
    private static final int MAX_RECENT_HISTORY = 6;

    private static final DateTimeFormatter CLOCK_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm:ss");
    private static final DateTimeFormatter TIME_ONLY_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final BlockageDetector blockageDetector = new BlockageDetector();
    private final SimulationService simulationService = new SimulationService();
    private final SerialCommunication serialCommunication;

    private final Deque<String> recentDistanceHistory = new ArrayDeque<>();
    private final ObservableList<String> activityLogItems = FXCollections.observableArrayList();
    private final XYChart.Series<String, Number> flowSeries = new XYChart.Series<>();

    private boolean simulationActive = false;
    private boolean hardwareConnected = false;
    private BlockageDetector.SensorHealth lastLoggedSensorHealth = null;

    // Header controls
    private Label modeBadgeLabel;
    private Label headerConnPill;
    private Label clockLabel;
    private HBox simulationBanner;

    // Hero Blockage Status controls
    private VBox heroStatusCard;
    private Label blockageStatusLabel;
    private Label blockageDescriptionLabel;
    private Label heroFlowValueLabel;
    private Label heroDistanceValueLabel;
    private Label stabilityBadgeLabel;
    private Label sensorHealthBadgeLabel;

    // Threshold indicator cards
    private VBox thresholdNormalBox;
    private VBox thresholdLowFlowBox;
    private VBox thresholdWaterLevelBox;
    private VBox thresholdPossibleBox;
    private VBox thresholdSevereBox;

    // Sensor Card 1 (Primary): YF-S201 Water Flow
    private Label flowStatusBadge;
    private Label flowRateValueLabel;
    private Label flowPulsesValueLabel;
    private Label flowTotalValueLabel;

    // Sensor Card 2 (Secondary): HC-SR04 Ultrasonic
    private Label ultrasonicStatusBadge;
    private Label ultrasonicValueLabel;
    private Label ultrasonicHistoryLabel;

    // Connection panel controls
    private ComboBox<SerialCommunication.PortInfo> portComboBox;
    private Button refreshPortsButton;
    private Button connectButton;
    private Button disconnectButton;
    private Circle connectionIndicatorDot;
    private Label serialStatusLabel;

    // Simulation controls
    private Button toggleSimulationButton;
    private VBox simulationControlsBox;
    private Slider simDistanceSlider;
    private Label simDistanceReadout;
    private Slider simFlowSlider;
    private Label simFlowReadout;
    private Button simErrorButton;
    private Button simFlowUnavailableButton;

    private Timeline clockTimeline;

    public DashboardController() {
        this.serialCommunication = new SerialCommunication(createSerialListener());
    }

    /**
     * Builds the complete dashboard root node.
     */
    public Parent createView() {
        VBox rootContainer = new VBox();
        rootContainer.getStyleClass().add("dashboard-container");

        HBox header = buildHeader();
        simulationBanner = buildSimulationBanner();

        HBox topRow = new HBox(16, buildHeroStatusPanel(), buildThresholdIndicatorPanel());
        HBox.setHgrow(topRow.getChildren().get(0), Priority.ALWAYS);

        HBox sensorCardsRow = new HBox(16, buildWaterFlowCard(), buildUltrasonicCard());
        HBox.setHgrow(sensorCardsRow.getChildren().get(0), Priority.ALWAYS);
        HBox.setHgrow(sensorCardsRow.getChildren().get(1), Priority.ALWAYS);

        VBox chartCard = buildChartCard();
        HBox.setHgrow(chartCard, Priority.ALWAYS);

        VBox rightSidebar = new VBox(16,
                buildConnectionPanel(),
                buildSimulationPanel(),
                buildActivityLogPanel()
        );
        rightSidebar.setMinWidth(380);
        rightSidebar.setPrefWidth(390);
        rightSidebar.setMaxWidth(420);

        HBox lowerRow = new HBox(16, chartCard, rightSidebar);
        VBox.setVgrow(lowerRow, Priority.ALWAYS);

        rootContainer.getChildren().addAll(
                header,
                simulationBanner,
                topRow,
                sensorCardsRow,
                lowerRow
        );

        ScrollPane scrollPane = new ScrollPane(rootContainer);
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("dashboard-scroll");

        initializeState();
        startClock();

        return scrollPane;
    }

    private HBox buildHeader() {
        Label badgeText = new Label("FM");
        badgeText.getStyleClass().add("brand-badge-text");
        VBox brandBadge = new VBox(badgeText);
        brandBadge.getStyleClass().add("brand-badge");

        Label title = new Label("FLOWMIND");
        title.getStyleClass().add("brand-title");
        Label subtitle = new Label("Smart Drainage Monitoring System");
        subtitle.getStyleClass().add("brand-subtitle");
        VBox titleBox = new VBox(2, title, subtitle);

        HBox left = new HBox(12, brandBadge, titleBox);
        left.setAlignment(Pos.CENTER_LEFT);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        modeBadgeLabel = new Label("HARDWARE MODE");
        modeBadgeLabel.getStyleClass().addAll("mode-pill", "mode-hardware");

        headerConnPill = new Label("ESP32: DISCONNECTED");
        headerConnPill.getStyleClass().addAll("conn-pill", "conn-disconnected");

        clockLabel = new Label(LocalDateTime.now().format(CLOCK_FORMAT));
        clockLabel.getStyleClass().add("header-clock");

        HBox right = new HBox(10, modeBadgeLabel, headerConnPill, clockLabel);
        right.setAlignment(Pos.CENTER_RIGHT);

        HBox header = new HBox(16, left, spacer, right);
        header.getStyleClass().add("header-bar");
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    private HBox buildSimulationBanner() {
        Label text = new Label("SIMULATION MODE ACTIVE — Displaying synthetic test readings. Not connected to physical ESP32 hardware.");
        text.getStyleClass().add("simulation-banner-text");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button exitSimBtn = new Button("Return to Hardware Mode");
        exitSimBtn.setOnAction(e -> disableSimulationMode());

        HBox banner = new HBox(12, text, spacer, exitSimBtn);
        banner.getStyleClass().add("simulation-banner");
        banner.setAlignment(Pos.CENTER_LEFT);
        banner.setVisible(false);
        banner.managedProperty().bind(banner.visibleProperty());
        return banner;
    }

    private VBox buildHeroStatusPanel() {
        Label eyebrow = new Label("COMBINED BLOCKAGE CLASSIFICATION");
        eyebrow.getStyleClass().add("card-eyebrow");

        blockageStatusLabel = new Label("SENSOR ERROR");
        blockageStatusLabel.getStyleClass().addAll("hero-status-label", "text-error");

        blockageDescriptionLabel = new Label("No sensor readings received. Connect ESP32 or enable Simulation Mode.");
        blockageDescriptionLabel.getStyleClass().add("metric-subtext");
        blockageDescriptionLabel.setWrapText(true);

        stabilityBadgeLabel = new Label("Stability: 3 readings (3-sample moving avg)");
        stabilityBadgeLabel.getStyleClass().add("stability-badge");

        sensorHealthBadgeLabel = new Label("SENSORS: OFFLINE");
        sensorHealthBadgeLabel.getStyleClass().addAll("sensor-health-badge", "sensor-health-offline");

        HBox badgesRow = new HBox(8, stabilityBadgeLabel, sensorHealthBadgeLabel);
        badgesRow.setAlignment(Pos.CENTER_LEFT);

        VBox leftCol = new VBox(6, eyebrow, blockageStatusLabel, blockageDescriptionLabel, badgesRow);
        HBox.setHgrow(leftCol, Priority.ALWAYS);

        Label flowCaption = new Label("PRIMARY FLOW RATE");
        flowCaption.getStyleClass().add("card-eyebrow");
        heroFlowValueLabel = new Label("--.-- L/min");
        heroFlowValueLabel.getStyleClass().add("hero-distance-value");
        heroDistanceValueLabel = new Label("Water Level: --.- cm");
        heroDistanceValueLabel.getStyleClass().add("metric-subtext");

        VBox distBox = new VBox(4, flowCaption, heroFlowValueLabel, heroDistanceValueLabel);
        distBox.getStyleClass().add("hero-distance-box");
        distBox.setMinWidth(185);

        HBox content = new HBox(20, leftCol, distBox);
        content.setAlignment(Pos.CENTER_LEFT);

        heroStatusCard = new VBox(content);
        heroStatusCard.getStyleClass().addAll("hero-status-card", "hero-status-error");
        return heroStatusCard;
    }

    private VBox buildThresholdIndicatorPanel() {
        Label title = new Label("COMBINED CLASSIFICATION RULES (FLOW PRIMARY)");
        title.getStyleClass().add("card-eyebrow");

        thresholdNormalBox = createThresholdRow("NORMAL", "≥ 1.50 L/min  |  > 20.0 cm", "text-normal");
        thresholdLowFlowBox = createThresholdRow("LOW FLOW WARNING", "< 1.50 L/min  |  > 20.0 cm", "text-warning");
        thresholdWaterLevelBox = createThresholdRow("WATER-LEVEL WARNING", "≥ 1.50 L/min  |  ≤ 12.0 cm", "text-water-warning");
        thresholdPossibleBox = createThresholdRow("POSSIBLE BLOCKAGE", "0.41–1.49 L/min  |  ≤ 20.0 cm", "text-minor");
        thresholdSevereBox = createThresholdRow("SEVERE BLOCKAGE LIKELY", "≤ 0.40 L/min  |  ≤ 20.0 cm", "text-severe");

        VBox panel = new VBox(7, title, thresholdNormalBox, thresholdLowFlowBox, thresholdWaterLevelBox, thresholdPossibleBox, thresholdSevereBox);
        panel.getStyleClass().add("card");
        panel.setMinWidth(340);
        panel.setPrefWidth(365);
        return panel;
    }

    private VBox createThresholdRow(String name, String range, String textStyleClass) {
        Label nameLbl = new Label(name);
        nameLbl.getStyleClass().addAll("threshold-name", textStyleClass);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label rangeLbl = new Label(range);
        rangeLbl.getStyleClass().add("threshold-range");

        HBox row = new HBox(10, nameLbl, spacer, rangeLbl);
        row.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(row);
        box.getStyleClass().add("threshold-item");
        return box;
    }

    private VBox buildUltrasonicCard() {
        Label title = new Label("Ultrasonic Water-Level Sensor");
        title.getStyleClass().add("card-title");

        Label modelTag = new Label("HC-SR04");
        modelTag.getStyleClass().add("sensor-tag");

        Label secTag = new Label("SECONDARY");
        secTag.getStyleClass().add("supplementary-tag");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        ultrasonicStatusBadge = new Label("OFFLINE");
        ultrasonicStatusBadge.getStyleClass().addAll("conn-pill", "conn-disconnected");

        HBox header = new HBox(8, title, modelTag, secTag, spacer, ultrasonicStatusBadge);
        header.setAlignment(Pos.CENTER_LEFT);

        ultrasonicValueLabel = new Label("--.- cm");
        ultrasonicValueLabel.getStyleClass().add("metric-value-large");

        Label sub = new Label("Secondary confirmation — rising/high water level confirms suspected blockage.");
        sub.getStyleClass().add("metric-subtext");
        sub.setWrapText(true);

        ultrasonicHistoryLabel = new Label("Recent readings: --");
        ultrasonicHistoryLabel.getStyleClass().add("history-text");
        VBox historyBox = new VBox(ultrasonicHistoryLabel);
        historyBox.getStyleClass().add("history-strip");

        VBox card = new VBox(10, header, ultrasonicValueLabel, sub, historyBox);
        card.getStyleClass().add("card");
        return card;
    }

    private VBox buildWaterFlowCard() {
        Label title = new Label("Water Flow Sensor");
        title.getStyleClass().add("card-title");

        Label modelTag = new Label("YF-S201");
        modelTag.getStyleClass().add("sensor-tag");

        Label primaryTag = new Label("PRIMARY");
        primaryTag.getStyleClass().add("primary-tag");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        flowStatusBadge = new Label("OFFLINE");
        flowStatusBadge.getStyleClass().addAll("conn-pill", "conn-disconnected");

        HBox header = new HBox(8, title, modelTag, primaryTag, spacer, flowStatusBadge);
        header.setAlignment(Pos.CENTER_LEFT);

        flowRateValueLabel = new Label("--.-- L/min");
        flowRateValueLabel.getStyleClass().add("metric-value-large");

        flowPulsesValueLabel = new Label("Pulse Rate: -- pulses/s");
        flowPulsesValueLabel.getStyleClass().add("metric-value-medium");

        flowTotalValueLabel = new Label("Total Pulse Count: --");
        flowTotalValueLabel.getStyleClass().add("metric-subtext");

        Label flowRole = new Label("Primary blockage input — smoothed flow rate (L/min, calibration factor 7.5) drives detection.");
        flowRole.getStyleClass().add("metric-subtext");
        flowRole.setWrapText(true);

        VBox card = new VBox(8, header, flowRateValueLabel, flowPulsesValueLabel, flowTotalValueLabel, flowRole);
        card.getStyleClass().add("card");
        return card;
    }

    private VBox buildChartCard() {
        Label title = new Label("Real-Time Water Flow Rate (Primary)");
        title.getStyleClass().add("card-title");
        Label subtitle = new Label("Latest 60 readings (L/min over time)");
        subtitle.getStyleClass().add("metric-subtext");

        HBox header = new HBox(10, title, subtitle);
        header.setAlignment(Pos.BASELINE_LEFT);

        CategoryAxis xAxis = new CategoryAxis();
        xAxis.setLabel("Time");
        xAxis.setAnimated(false);

        NumberAxis yAxis = new NumberAxis(0, 5, 0.5);
        yAxis.setLabel("Flow Rate (L/min)");
        yAxis.setAutoRanging(true);
        yAxis.setAnimated(false);

        LineChart<String, Number> lineChart = new LineChart<>(xAxis, yAxis);
        lineChart.setAnimated(false);
        lineChart.setLegendVisible(false);
        lineChart.setCreateSymbols(true);
        lineChart.setMinHeight(340);
        VBox.setVgrow(lineChart, Priority.ALWAYS);

        flowSeries.setName("Flow Rate (L/min)");
        lineChart.getData().add(flowSeries);

        VBox card = new VBox(10, header, lineChart);
        card.getStyleClass().add("card");
        return card;
    }

    private VBox buildConnectionPanel() {
        Label title = new Label("ESP32 Serial Connection");
        title.getStyleClass().add("card-title");

        connectionIndicatorDot = new Circle(5, Color.web("#64748B"));
        Label baudLabel = new Label("115200 baud");
        baudLabel.getStyleClass().add("metric-subtext");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox header = new HBox(8, connectionIndicatorDot, title, spacer, baudLabel);
        header.setAlignment(Pos.CENTER_LEFT);

        portComboBox = new ComboBox<>();
        portComboBox.setPromptText("Select ESP32 COM Port");
        portComboBox.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(portComboBox, Priority.ALWAYS);

        refreshPortsButton = new Button("Refresh");
        refreshPortsButton.setOnAction(e -> refreshPorts());

        HBox portRow = new HBox(8, portComboBox, refreshPortsButton);
        portRow.setAlignment(Pos.CENTER_LEFT);

        connectButton = new Button("Connect");
        connectButton.getStyleClass().add("btn-primary");
        connectButton.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(connectButton, Priority.ALWAYS);
        connectButton.setOnAction(e -> handleConnect());

        disconnectButton = new Button("Disconnect");
        disconnectButton.getStyleClass().add("btn-danger");
        disconnectButton.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(disconnectButton, Priority.ALWAYS);
        disconnectButton.setOnAction(e -> handleDisconnect());

        HBox btnRow = new HBox(8, connectButton, disconnectButton);

        serialStatusLabel = new Label("Disconnected — select a COM port or enable Simulation Mode.");
        serialStatusLabel.getStyleClass().add("metric-subtext");
        serialStatusLabel.setWrapText(true);

        VBox panel = new VBox(10, header, portRow, btnRow, serialStatusLabel);
        panel.getStyleClass().add("card");
        return panel;
    }

    private VBox buildSimulationPanel() {
        Label title = new Label("Simulation Mode");
        title.getStyleClass().add("card-title");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        toggleSimulationButton = new Button("Enable Simulation");
        toggleSimulationButton.setOnAction(e -> {
            if (simulationActive) {
                disableSimulationMode();
            } else {
                enableSimulationMode();
            }
        });

        HBox header = new HBox(8, title, spacer, toggleSimulationButton);
        header.setAlignment(Pos.CENTER_LEFT);

        // Preset buttons (6 scenarios: Normal Flow, Reduced Flow, Water-Level Warning, Possible Blockage, Severe Blockage, No Flow)
        Button normalBtn = new Button("Normal Flow");
        normalBtn.getStyleClass().add("btn-preset-normal");
        normalBtn.setOnAction(e -> applySimulationPreset(26.5, 14, "Normal Flow"));

        Button reducedBtn = new Button("Low Flow Warn");
        reducedBtn.getStyleClass().add("btn-preset-reduced");
        reducedBtn.setOnAction(e -> applySimulationPreset(24.0, 6, "Low Flow Warning"));

        Button waterWarnBtn = new Button("Water-Lvl Warn");
        waterWarnBtn.getStyleClass().add("btn-preset-noflow");
        waterWarnBtn.setOnAction(e -> applySimulationPreset(10.0, 14, "Water-Level Warning"));

        HBox presetsRow1 = new HBox(6, normalBtn, reducedBtn, waterWarnBtn);
        presetsRow1.getChildren().forEach(n -> HBox.setHgrow(n, Priority.ALWAYS));
        presetsRow1.getChildren().forEach(n -> ((Button) n).setMaxWidth(Double.MAX_VALUE));

        Button possibleBtn = new Button("Possible Block");
        possibleBtn.getStyleClass().add("btn-preset-minor");
        possibleBtn.setOnAction(e -> applySimulationPreset(17.5, 6, "Possible Blockage"));

        Button severeBtn = new Button("Severe Block");
        severeBtn.getStyleClass().add("btn-preset-severe");
        severeBtn.setOnAction(e -> applySimulationPreset(8.0, 1, "Severe Blockage Likely"));

        Button noFlowBtn = new Button("No Flow");
        noFlowBtn.getStyleClass().add("btn-preset-moderate");
        noFlowBtn.setOnAction(e -> applySimulationPreset(25.0, 0, "No Flow (Normal Level)"));

        HBox presetsRow2 = new HBox(6, possibleBtn, severeBtn, noFlowBtn);
        presetsRow2.getChildren().forEach(n -> HBox.setHgrow(n, Priority.ALWAYS));
        presetsRow2.getChildren().forEach(n -> ((Button) n).setMaxWidth(Double.MAX_VALUE));

        // Distance slider
        simDistanceReadout = new Label("26.5 cm");
        simDistanceReadout.getStyleClass().add("history-text");
        HBox distLabelRow = new HBox(new Label("Simulated Distance:"), new Region(), simDistanceReadout);
        HBox.setHgrow(distLabelRow.getChildren().get(1), Priority.ALWAYS);
        ((Label) distLabelRow.getChildren().get(0)).getStyleClass().add("metric-subtext");

        simDistanceSlider = new Slider(0, 45, 26.5);
        simDistanceSlider.valueProperty().addListener((obs, oldV, newV) -> {
            double val = Math.round(newV.doubleValue() * 10.0) / 10.0;
            simulationService.setTargetDistanceCm(val);
            simDistanceReadout.setText(String.format("%.1f cm", val));
        });

        // Flow slider
        simFlowReadout = new Label("14 pulses/s");
        simFlowReadout.getStyleClass().add("history-text");
        HBox flowLabelRow = new HBox(new Label("Simulated Flow:"), new Region(), simFlowReadout);
        HBox.setHgrow(flowLabelRow.getChildren().get(1), Priority.ALWAYS);
        ((Label) flowLabelRow.getChildren().get(0)).getStyleClass().add("metric-subtext");

        simFlowSlider = new Slider(0, 50, 14);
        simFlowSlider.valueProperty().addListener((obs, oldV, newV) -> {
            int val = newV.intValue();
            simulationService.setTargetPulsesPerSecond(val);
            simFlowReadout.setText(val + " pulses/s");
        });

        simErrorButton = new Button("Ultrasonic Error");
        simErrorButton.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(simErrorButton, Priority.ALWAYS);
        simErrorButton.setOnAction(e -> {
            boolean next = !simulationService.isSimulateSensorError();
            simulationService.setSimulateSensorError(next);
            simErrorButton.setText(next ? "Clear Ultrasonic Err" : "Ultrasonic Error");
            logEvent(next ? "Simulation: Ultrasonic sensor error injected." : "Simulation: Ultrasonic error cleared.");
        });

        simFlowUnavailableButton = new Button("Flow Unavailable");
        simFlowUnavailableButton.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(simFlowUnavailableButton, Priority.ALWAYS);
        simFlowUnavailableButton.setOnAction(e -> {
            boolean next = !simulationService.isSimulateFlowUnavailable();
            simulationService.setSimulateFlowUnavailable(next);
            simFlowUnavailableButton.setText(next ? "Restore Flow Data" : "Flow Unavailable");
            logEvent(next ? "Simulation: Flow sensor marked unavailable (PARTIAL SENSOR DATA)." : "Simulation: Flow sensor data restored.");
        });

        HBox faultRow = new HBox(6, simErrorButton, simFlowUnavailableButton);

        simulationControlsBox = new VBox(8, presetsRow1, presetsRow2, distLabelRow, simDistanceSlider, flowLabelRow, simFlowSlider, faultRow);
        simulationControlsBox.setDisable(true);

        VBox panel = new VBox(10, header, simulationControlsBox);
        panel.getStyleClass().add("card");
        return panel;
    }

    private VBox buildActivityLogPanel() {
        Label title = new Label("Activity Log");
        title.getStyleClass().add("card-title");
        Label cap = new Label("Latest 50 events");
        cap.getStyleClass().add("metric-subtext");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox header = new HBox(8, title, spacer, cap);
        header.setAlignment(Pos.CENTER_LEFT);

        ListView<String> logList = new ListView<>(activityLogItems);
        logList.getStyleClass().add("activity-log");
        logList.setPrefHeight(175);
        logList.setMinHeight(140);

        VBox panel = new VBox(8, header, logList);
        panel.getStyleClass().add("card");
        return panel;
    }

    private void initializeState() {
        refreshPorts();
        updateConnectionButtons();
        logEvent("FLOWMIND dashboard initialized in Hardware Mode.");
    }

    private void startClock() {
        clockTimeline = new Timeline(new KeyFrame(Duration.seconds(1), e ->
                clockLabel.setText(LocalDateTime.now().format(CLOCK_FORMAT))
        ));
        clockTimeline.setCycleCount(Timeline.INDEFINITE);
        clockTimeline.play();
    }

    private void refreshPorts() {
        List<SerialCommunication.PortInfo> ports = serialCommunication.detectAvailablePorts();
        SerialCommunication.PortInfo previousSelection = portComboBox.getValue();
        portComboBox.getItems().setAll(ports);

        if (ports.isEmpty()) {
            serialStatusLabel.setText("No COM ports detected. Connect ESP32 via USB and click Refresh.");
        } else {
            if (previousSelection != null) {
                ports.stream()
                        .filter(p -> p.systemPortName().equals(previousSelection.systemPortName()))
                        .findFirst()
                        .ifPresent(portComboBox::setValue);
            }
            if (portComboBox.getValue() == null) {
                portComboBox.getSelectionModel().selectFirst();
            }
            if (!hardwareConnected && !simulationActive) {
                serialStatusLabel.setText(ports.size() + " COM port(s) detected. Ready to connect at 115200 baud.");
            }
        }
    }

    private void handleConnect() {
        if (simulationActive) {
            disableSimulationMode();
        }
        SerialCommunication.PortInfo selected = portComboBox.getValue();
        if (selected == null) {
            serialStatusLabel.setText("Please select a COM port first.");
            logEvent("Connection attempt failed: no COM port selected.");
            return;
        }
        serialStatusLabel.setText("Connecting to " + selected.systemPortName() + " at 115200 baud...");
        serialCommunication.connect(selected.systemPortName());
    }

    private void handleDisconnect() {
        serialCommunication.disconnect();
    }

    private void enableSimulationMode() {
        if (hardwareConnected) {
            serialCommunication.disconnect();
        }
        simulationActive = true;
        resetTelemetryDisplay();
        simulationService.resetCounters();

        toggleSimulationButton.setText("Return to Hardware Mode");
        toggleSimulationButton.getStyleClass().add("btn-sim-active");
        simulationControlsBox.setDisable(false);
        simulationBanner.setVisible(true);

        modeBadgeLabel.setText("SIMULATION MODE");
        modeBadgeLabel.getStyleClass().remove("mode-hardware");
        if (!modeBadgeLabel.getStyleClass().contains("mode-simulation")) {
            modeBadgeLabel.getStyleClass().add("mode-simulation");
        }

        headerConnPill.setText("ESP32: SIMULATING");
        headerConnPill.getStyleClass().removeAll("conn-connected", "conn-disconnected");
        headerConnPill.getStyleClass().add("conn-simulating");

        connectionIndicatorDot.setFill(Color.web("#A855F7"));
        serialStatusLabel.setText("Hardware serial paused while Simulation Mode is active.");

        updateConnectionButtons();
        logEvent("Simulation mode enabled.");

        simulationService.start(data -> Platform.runLater(() -> {
            if (simulationActive) {
                handleIncomingReading(data);
            }
        }));
    }

    private void disableSimulationMode() {
        if (!simulationActive) {
            return;
        }
        simulationService.stop();
        simulationService.setSimulateSensorError(false);
        simulationService.setSimulateFlowUnavailable(false);
        simErrorButton.setText("Ultrasonic Error");
        simFlowUnavailableButton.setText("Flow Unavailable");
        simulationActive = false;

        toggleSimulationButton.setText("Enable Simulation");
        toggleSimulationButton.getStyleClass().remove("btn-sim-active");
        simulationControlsBox.setDisable(true);
        simulationBanner.setVisible(false);

        modeBadgeLabel.setText("HARDWARE MODE");
        modeBadgeLabel.getStyleClass().remove("mode-simulation");
        if (!modeBadgeLabel.getStyleClass().contains("mode-hardware")) {
            modeBadgeLabel.getStyleClass().add("mode-hardware");
        }

        headerConnPill.setText("ESP32: DISCONNECTED");
        headerConnPill.getStyleClass().removeAll("conn-connected", "conn-simulating");
        headerConnPill.getStyleClass().add("conn-disconnected");

        connectionIndicatorDot.setFill(Color.web("#64748B"));
        serialStatusLabel.setText("Returned to Hardware Mode. Select COM port and click Connect.");

        resetTelemetryDisplay();
        updateConnectionButtons();
        logEvent("Returned to Hardware Mode.");
    }

    private void applySimulationPreset(double distanceCm, int pulsesPerSec, String label) {
        simulationService.setSimulateSensorError(false);
        simulationService.setSimulateFlowUnavailable(false);
        simErrorButton.setText("Ultrasonic Error");
        simFlowUnavailableButton.setText("Flow Unavailable");
        simDistanceSlider.setValue(distanceCm);
        simFlowSlider.setValue(pulsesPerSec);
        simulationService.setTargetDistanceCm(distanceCm);
        simulationService.setTargetPulsesPerSecond(pulsesPerSec);
        logEvent("Simulation scenario selected: " + label + " (" + distanceCm + " cm, " + pulsesPerSec + " pulses/s)");
    }

    private void handleIncomingReading(SensorData data) {
        double calibrationFactor = blockageDetector.getConfig().calibrationFactor();

        // Update primary water flow sensor card (YF-S201)
        if (data.isFlowValid()) {
            double flowLpm = data.flowRateLpm(calibrationFactor);
            String formattedFlow = String.format("%.2f L/min", flowLpm);
            heroFlowValueLabel.setText(formattedFlow);
            flowRateValueLabel.setText(formattedFlow);
            flowPulsesValueLabel.setText("Pulse Rate: " + data.pulsesPerSecond() + " pulses/s");

            flowStatusBadge.setText(data.simulated() ? "SIMULATED" : "ONLINE");
            flowStatusBadge.getStyleClass().removeAll("conn-disconnected", "conn-simulating", "conn-connected");
            flowStatusBadge.getStyleClass().add(data.simulated() ? "conn-simulating" : "conn-connected");

            appendFlowChartPoint(data, flowLpm);
        } else {
            heroFlowValueLabel.setText("ERR");
            flowRateValueLabel.setText("UNAVAILABLE");
            flowPulsesValueLabel.setText("Pulse Rate: -- pulses/s");

            flowStatusBadge.setText("UNAVAILABLE");
            flowStatusBadge.getStyleClass().removeAll("conn-disconnected", "conn-simulating", "conn-connected");
            flowStatusBadge.getStyleClass().add("conn-disconnected");
            if (lastLoggedSensorHealth != BlockageDetector.SensorHealth.PARTIAL_FLOW_UNAVAILABLE
                    && lastLoggedSensorHealth != BlockageDetector.SensorHealth.SENSORS_ERROR) {
                logEvent("Primary flow sensor (YF-S201) unavailable or invalid.");
            }
        }

        if (data.isTotalPulsesValid()) {
            flowTotalValueLabel.setText(String.format("Total Pulse Count: %,d", data.totalPulses()));
        } else {
            flowTotalValueLabel.setText("Total Pulse Count: --");
        }

        // Run Java-side flow-primary blockage detection with ultrasonic secondary confirmation
        BlockageDetector.DetectionResult result = blockageDetector.processReading(data);

        // Update secondary ultrasonic sensor card (HC-SR04)
        if (data.isDistanceValid()) {
            String formattedDist = String.format("%.1f cm", data.distanceCm());
            heroDistanceValueLabel.setText("Water Level: " + formattedDist);
            ultrasonicValueLabel.setText(formattedDist);

            ultrasonicStatusBadge.setText(data.simulated() ? "SIMULATED" : "ONLINE");
            ultrasonicStatusBadge.getStyleClass().removeAll("conn-disconnected", "conn-simulating", "conn-connected");
            ultrasonicStatusBadge.getStyleClass().add(data.simulated() ? "conn-simulating" : "conn-connected");

            appendDistanceHistory(String.format("%.1f", data.distanceCm()));
        } else {
            heroDistanceValueLabel.setText("Water Level: ERR");
            ultrasonicValueLabel.setText("ERR");

            ultrasonicStatusBadge.setText("ERROR");
            ultrasonicStatusBadge.getStyleClass().removeAll("conn-disconnected", "conn-simulating", "conn-connected");
            ultrasonicStatusBadge.getStyleClass().add("conn-disconnected");
        }

        if (result.sensorHealth() != lastLoggedSensorHealth) {
            if (result.sensorHealth() == BlockageDetector.SensorHealth.PARTIAL_ULTRASONIC_UNAVAILABLE) {
                logEvent("PARTIAL SENSOR DATA: Ultrasonic secondary confirmation unavailable; classifying from primary flow only.");
            } else if (result.sensorHealth() == BlockageDetector.SensorHealth.PARTIAL_FLOW_UNAVAILABLE) {
                logEvent("PARTIAL SENSOR DATA: Primary YF-S201 flow sensor unavailable.");
            } else if (result.sensorHealth() == BlockageDetector.SensorHealth.BOTH_VALID && lastLoggedSensorHealth != null) {
                logEvent("Both sensors providing valid data (YF-S201 Primary + HC-SR04 Secondary).");
            }
            lastLoggedSensorHealth = result.sensorHealth();
        }

        updateBlockagePanel(result);

        if (result.statusChanged()) {
            logEvent("Combined blockage status changed: " + result.previousStatus().getDisplayName()
                    + " -> " + result.displayedStatus().getDisplayName()
                    + " (" + result.explanation() + ")");
        }
    }

    private void updateBlockagePanel(BlockageDetector.DetectionResult result) {
        BlockageStatus status = result.displayedStatus();
        blockageStatusLabel.setText(status.getDisplayName());
        blockageDescriptionLabel.setText(result.explanation());

        // Update hero card & label styles
        heroStatusCard.getStyleClass().removeAll(
                "hero-status-normal", "hero-status-warning", "hero-status-water-warning",
                "hero-status-minor", "hero-status-moderate", "hero-status-severe", "hero-status-error"
        );
        blockageStatusLabel.getStyleClass().removeAll(
                "text-normal", "text-warning", "text-water-warning",
                "text-minor", "text-moderate", "text-severe", "text-error"
        );

        switch (status) {
            case NORMAL -> {
                heroStatusCard.getStyleClass().add("hero-status-normal");
                blockageStatusLabel.getStyleClass().add("text-normal");
            }
            case LOW_FLOW_WARNING -> {
                heroStatusCard.getStyleClass().add("hero-status-warning");
                blockageStatusLabel.getStyleClass().add("text-warning");
            }
            case WATER_LEVEL_WARNING -> {
                heroStatusCard.getStyleClass().add("hero-status-water-warning");
                blockageStatusLabel.getStyleClass().add("text-water-warning");
            }
            case POSSIBLE_BLOCKAGE -> {
                heroStatusCard.getStyleClass().add("hero-status-minor");
                blockageStatusLabel.getStyleClass().add("text-minor");
            }
            case SEVERE_BLOCKAGE -> {
                heroStatusCard.getStyleClass().add("hero-status-severe");
                blockageStatusLabel.getStyleClass().add("text-severe");
            }
            case SENSOR_ERROR -> {
                heroStatusCard.getStyleClass().add("hero-status-error");
                blockageStatusLabel.getStyleClass().add("text-error");
            }
        }

        if (status == BlockageStatus.SENSOR_ERROR && result.rawCategory() == BlockageStatus.SENSOR_ERROR) {
            stabilityBadgeLabel.setText("Stability: Halted — Primary flow sensor unavailable");
        } else if (result.isPendingTransition()) {
            stabilityBadgeLabel.setText(String.format(
                    "Confirming %s (%d/%d consecutive readings)",
                    result.rawCategory().getDisplayName(),
                    result.consecutiveCount(),
                    result.requiredCount()
            ));
        } else {
            stabilityBadgeLabel.setText(String.format(
                    "Confirmed (%d/%d readings, %d-sample avg)",
                    result.consecutiveCount(),
                    result.requiredCount(),
                    blockageDetector.getConfig().averagingWindowSize()
            ));
        }

        sensorHealthBadgeLabel.getStyleClass().removeAll(
                "sensor-health-both", "sensor-health-partial", "sensor-health-error", "sensor-health-offline"
        );
        switch (result.sensorHealth()) {
            case BOTH_VALID -> {
                sensorHealthBadgeLabel.setText("SENSORS: BOTH VALID");
                sensorHealthBadgeLabel.getStyleClass().add("sensor-health-both");
            }
            case PARTIAL_ULTRASONIC_UNAVAILABLE, PARTIAL_FLOW_UNAVAILABLE -> {
                sensorHealthBadgeLabel.setText("PARTIAL SENSOR DATA");
                sensorHealthBadgeLabel.getStyleClass().add("sensor-health-partial");
            }
            case SENSORS_ERROR -> {
                sensorHealthBadgeLabel.setText("SENSOR ERROR");
                sensorHealthBadgeLabel.getStyleClass().add("sensor-health-error");
            }
        }

        updateThresholdHighlight(status);
    }

    private void updateThresholdHighlight(BlockageStatus status) {
        thresholdNormalBox.getStyleClass().remove("threshold-active-normal");
        thresholdLowFlowBox.getStyleClass().remove("threshold-active-warning");
        thresholdWaterLevelBox.getStyleClass().remove("threshold-active-water-warning");
        thresholdPossibleBox.getStyleClass().remove("threshold-active-minor");
        thresholdSevereBox.getStyleClass().remove("threshold-active-severe");

        switch (status) {
            case NORMAL -> thresholdNormalBox.getStyleClass().add("threshold-active-normal");
            case LOW_FLOW_WARNING -> thresholdLowFlowBox.getStyleClass().add("threshold-active-warning");
            case WATER_LEVEL_WARNING -> thresholdWaterLevelBox.getStyleClass().add("threshold-active-water-warning");
            case POSSIBLE_BLOCKAGE -> thresholdPossibleBox.getStyleClass().add("threshold-active-minor");
            case SEVERE_BLOCKAGE -> thresholdSevereBox.getStyleClass().add("threshold-active-severe");
            case SENSOR_ERROR -> { /* No threshold highlighted */ }
        }
    }

    private void appendDistanceHistory(String formattedValue) {
        recentDistanceHistory.addLast(formattedValue);
        while (recentDistanceHistory.size() > MAX_RECENT_HISTORY) {
            recentDistanceHistory.removeFirst();
        }
        ultrasonicHistoryLabel.setText("Recent (cm): " + String.join("  →  ", recentDistanceHistory));
    }

    private void appendFlowChartPoint(SensorData data, double flowLpm) {
        String timeLabel = TIME_ONLY_FORMAT.format(data.timestamp().atZone(ZoneId.systemDefault()));
        ObservableList<XYChart.Data<String, Number>> points = flowSeries.getData();
        points.add(new XYChart.Data<>(timeLabel, Math.round(flowLpm * 100.0) / 100.0));
        while (points.size() > MAX_CHART_POINTS) {
            points.remove(0);
        }
    }

    private void resetTelemetryDisplay() {
        blockageDetector.reset();
        lastLoggedSensorHealth = null;
        recentDistanceHistory.clear();
        flowSeries.getData().clear();

        heroFlowValueLabel.setText("--.-- L/min");
        heroDistanceValueLabel.setText("Water Level: --.- cm");
        ultrasonicValueLabel.setText("--.- cm");
        ultrasonicHistoryLabel.setText("Recent readings: --");
        ultrasonicStatusBadge.setText("OFFLINE");
        ultrasonicStatusBadge.getStyleClass().removeAll("conn-connected", "conn-simulating");
        ultrasonicStatusBadge.getStyleClass().add("conn-disconnected");

        flowStatusBadge.setText("OFFLINE");
        flowStatusBadge.getStyleClass().removeAll("conn-connected", "conn-simulating");
        flowStatusBadge.getStyleClass().add("conn-disconnected");
        flowRateValueLabel.setText("--.-- L/min");
        flowPulsesValueLabel.setText("Pulse Rate: -- pulses/s");
        flowTotalValueLabel.setText("Total Pulse Count: --");

        blockageStatusLabel.setText("SENSOR ERROR");
        blockageDescriptionLabel.setText("No sensor readings received. Connect ESP32 or enable Simulation Mode.");
        stabilityBadgeLabel.setText("Stability: 3 readings (3-sample moving avg)");
        sensorHealthBadgeLabel.setText("SENSORS: OFFLINE");
        sensorHealthBadgeLabel.getStyleClass().removeAll(
                "sensor-health-both", "sensor-health-partial", "sensor-health-error"
        );
        sensorHealthBadgeLabel.getStyleClass().add("sensor-health-offline");

        heroStatusCard.getStyleClass().removeAll(
                "hero-status-normal", "hero-status-warning", "hero-status-water-warning",
                "hero-status-minor", "hero-status-moderate", "hero-status-severe", "hero-status-error"
        );
        heroStatusCard.getStyleClass().add("hero-status-error");
        blockageStatusLabel.getStyleClass().removeAll(
                "text-normal", "text-warning", "text-water-warning",
                "text-minor", "text-moderate", "text-severe", "text-error"
        );
        blockageStatusLabel.getStyleClass().add("text-error");
        updateThresholdHighlight(BlockageStatus.SENSOR_ERROR);
    }

    private void updateConnectionButtons() {
        connectButton.setDisable(hardwareConnected || simulationActive);
        disconnectButton.setDisable(!hardwareConnected);
        portComboBox.setDisable(hardwareConnected || simulationActive);
        refreshPortsButton.setDisable(hardwareConnected || simulationActive);
    }

    private void logEvent(String message) {
        String timestamp = LocalDateTime.now().format(TIME_ONLY_FORMAT);
        activityLogItems.add(0, "[" + timestamp + "] " + message);
        while (activityLogItems.size() > MAX_LOG_ENTRIES) {
            activityLogItems.remove(activityLogItems.size() - 1);
        }
    }

    private SerialCommunication.SerialListener createSerialListener() {
        return new SerialCommunication.SerialListener() {
            @Override
            public void onConnected(String portName) {
                Platform.runLater(() -> {
                    hardwareConnected = true;
                    resetTelemetryDisplay();
                    connectionIndicatorDot.setFill(Color.web("#22C55E"));
                    serialStatusLabel.setText("Connected to " + portName + " at 115200 baud. Listening for sensor data...");
                    headerConnPill.setText("ESP32: CONNECTED (" + portName + ")");
                    headerConnPill.getStyleClass().removeAll("conn-disconnected", "conn-simulating");
                    headerConnPill.getStyleClass().add("conn-connected");
                    updateConnectionButtons();
                    logEvent("ESP32 connected on " + portName + " (115200 baud).");
                });
            }

            @Override
            public void onDisconnected(String reason, boolean unexpected) {
                Platform.runLater(() -> {
                    hardwareConnected = false;
                    if (!simulationActive) {
                        connectionIndicatorDot.setFill(unexpected ? Color.web("#EF4444") : Color.web("#64748B"));
                        serialStatusLabel.setText(reason);
                        headerConnPill.setText("ESP32: DISCONNECTED");
                        headerConnPill.getStyleClass().removeAll("conn-connected", "conn-simulating");
                        headerConnPill.getStyleClass().add("conn-disconnected");
                        resetTelemetryDisplay();
                    }
                    updateConnectionButtons();
                    logEvent("ESP32 disconnected: " + reason);
                });
            }

            @Override
            public void onDataReceived(SensorData data) {
                Platform.runLater(() -> {
                    if (!simulationActive && hardwareConnected) {
                        handleIncomingReading(data);
                    }
                });
            }

            @Override
            public void onInvalidData(String rawLine, String errorMessage) {
                Platform.runLater(() -> {
                    if (!simulationActive && hardwareConnected) {
                        logEvent("Invalid serial data received: '" + rawLine + "' (" + errorMessage + ")");
                    }
                });
            }

            @Override
            public void onError(String message) {
                Platform.runLater(() -> {
                    if (!simulationActive) {
                        connectionIndicatorDot.setFill(Color.web("#EF4444"));
                        serialStatusLabel.setText("Error: " + message);
                    }
                    logEvent("Serial error: " + message);
                });
            }
        };
    }

    public void shutdown() {
        if (clockTimeline != null) {
            clockTimeline.stop();
        }
        simulationService.shutdown();
        serialCommunication.disconnect();
    }
}
