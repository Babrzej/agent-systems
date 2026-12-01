package org.example.gui;

import org.example.agents.NegotiationAgent;
import org.example.agents.UserAgent;
import org.example.models.TravelPlan;
import org.example.models.TravelRequest;
import org.example.utils.GuiLogBus;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.List;

public class TravelPlannerGUI extends JFrame {
    private final JTextField originField = new JTextField("Krakow", 8);
    private final JTextField destField = new JTextField("Warsaw", 8);
    private final JTextField maxTransportField = new JTextField("243.87", 6);
    private final JTextField maxHotelField = new JTextField("199.25", 6);
    private final JTextField nightsField = new JTextField("5", 3);
    private final JCheckBox negotiateCheck = new JCheckBox("Negotiate", true);
    private final JComboBox<String> strategyCombo = new JComboBox<>(new String[]{"LINEAR", "CONCEDER", "BOULWARE"});

    private final JTextArea outputArea = new JTextArea(7, 70);
    private final JProgressBar roundProgressBar = new JProgressBar(0, NegotiationAgent.MAX_ROUNDS);
    private final JLabel negotiationStatusLabel = new JLabel("Status: Idle");
    private final DefaultTableModel negotiationTableModel;
    private final JTable negotiationTable;
    private final JTextArea aclLogArea = new JTextArea(12, 45);

    public TravelPlannerGUI(UserAgent userAgent) {
        setTitle("Travel Planner - Negotiation Progress & Communication Logs");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        top.add(new JLabel("Origin:")); top.add(originField);
        top.add(new JLabel("Dest:")); top.add(destField);
        top.add(new JLabel("Max Trans (€):")); top.add(maxTransportField);
        top.add(new JLabel("Max Hotel (€):")); top.add(maxHotelField);
        top.add(new JLabel("Nights:")); top.add(nightsField);
        top.add(negotiateCheck);
        top.add(new JLabel("Strategy:")); top.add(strategyCombo);

        JButton sendBtn = new JButton("Send Request");
        JButton clearBtn = new JButton("Clear Logs");
        top.add(sendBtn);
        top.add(clearBtn);
        add(top, BorderLayout.NORTH);

        negotiateCheck.addActionListener(e -> strategyCombo.setEnabled(negotiateCheck.isSelected()));

        outputArea.setEditable(false);
        outputArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane plansScroll = new JScrollPane(outputArea);
        plansScroll.setBorder(new TitledBorder("Travel Plans"));

        JPanel negPanel = new JPanel(new BorderLayout(4, 4));
        negPanel.setBorder(new TitledBorder("Negotiation Progress"));

        JPanel negHeader = new JPanel(new BorderLayout(8, 2));
        roundProgressBar.setStringPainted(true);
        roundProgressBar.setString("Round 0 / " + NegotiationAgent.MAX_ROUNDS);
        negHeader.add(negotiationStatusLabel, BorderLayout.WEST);
        negHeader.add(roundProgressBar, BorderLayout.CENTER);
        negPanel.add(negHeader, BorderLayout.NORTH);

        String[] cols = {"Property", "Round", "Agent", "Performative", "Price (€)", "Details"};
        negotiationTableModel = new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        negotiationTable = new JTable(negotiationTableModel);
        negotiationTable.setFillsViewportHeight(true);
        negPanel.add(new JScrollPane(negotiationTable), BorderLayout.CENTER);

        aclLogArea.setEditable(false);
        aclLogArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        JScrollPane aclScroll = new JScrollPane(aclLogArea);
        aclScroll.setBorder(new TitledBorder("Agent Communication & DF Logs"));

        JSplitPane bottomSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, negPanel, aclScroll);
        bottomSplit.setResizeWeight(0.52);

        JSplitPane mainSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, plansScroll, bottomSplit);
        mainSplit.setResizeWeight(0.35);
        add(mainSplit, BorderLayout.CENTER);

        GuiLogBus.setListeners(this::appendLogLine, this::appendNegotiationStep);

        sendBtn.addActionListener(e -> {
            NegotiationAgent.setDefaultStrategy((String) strategyCombo.getSelectedItem());
            TravelRequest req = new TravelRequest(
                    "R0001",
                    originField.getText().trim(),
                    destField.getText().trim(),
                    Double.parseDouble(maxTransportField.getText().trim()),
                    Double.parseDouble(maxHotelField.getText().trim()),
                    Integer.parseInt(nightsField.getText().trim()),
                    "ANY", 258, 7.8, 4.9,
                    negotiateCheck.isSelected()
            );

            negotiationTableModel.setRowCount(0);
            roundProgressBar.setValue(0);
            roundProgressBar.setString("Round 0 / " + NegotiationAgent.MAX_ROUNDS);
            negotiationStatusLabel.setText(req.isNegotiationEnabled()
                    ? "Status: Ready (" + NegotiationAgent.getDefaultStrategy() + ")"
                    : "Status: Negotiation disabled");

            outputArea.setText("Sending REQUEST to PlannerAgent...\n");
            userAgent.sendTravelRequest(req);
        });

        clearBtn.addActionListener(e -> {
            aclLogArea.setText("");
            negotiationTableModel.setRowCount(0);
            roundProgressBar.setValue(0);
            roundProgressBar.setString("Round 0 / " + NegotiationAgent.MAX_ROUNDS);
            negotiationStatusLabel.setText("Status: Idle");
        });

        setSize(1100, 660);
        setLocationRelativeTo(null);
    }

    private void appendLogLine(String line) {
        aclLogArea.append(line + "\n");
        aclLogArea.setCaretPosition(aclLogArea.getDocument().getLength());
    }

    private void appendNegotiationStep(String propertyName, int round, int maxRounds,
                                       String actor, String action, double priceEur, String details) {
        roundProgressBar.setMaximum(maxRounds);
        roundProgressBar.setValue(Math.min(round, maxRounds));
        roundProgressBar.setString("Round " + round + " / " + maxRounds);

        if (action.contains("ACCEPT") || action.contains("Confirmed")) {
            negotiationStatusLabel.setText(String.format("Status: Agreement on %s (€%.2f)", propertyName, priceEur));
        } else if (action.contains("REJECT") || action.contains("REFUSE")) {
            negotiationStatusLabel.setText("Status: No agreement on " + propertyName);
        } else {
            negotiationStatusLabel.setText("Status: Negotiating " + propertyName + " (Round " + round + ")");
        }

        negotiationTableModel.addRow(new Object[]{
                propertyName,
                round + "/" + maxRounds,
                actor,
                action,
                String.format("€%.2f", priceEur),
                details
        });
        int lastRow = negotiationTableModel.getRowCount() - 1;
        if (lastRow >= 0) {
            negotiationTable.scrollRectToVisible(negotiationTable.getCellRect(lastRow, 0, true));
        }
    }

    public void showResults(List<TravelPlan> plans) {
        outputArea.setText("Received " + plans.size() + " plan(s) via INFORM:\n\n");
        for (TravelPlan p : plans) {
            String negTag = p.isNegotiated() ? " [NEGOTIATED]" : "";
            outputArea.append(String.format("- %s (%s) + %s (%d nights @ €%.2f/night)%s | Total: €%.2f%n",
                    p.getTransport().getProvider(),
                    p.getTransport().getMode(),
                    p.getAccommodation().getPropertyName(),
                    p.getNights(),
                    p.getAccommodation().getNightlyPriceEur(),
                    negTag,
                    p.getTotalPriceEur()));
        }
    }
}
