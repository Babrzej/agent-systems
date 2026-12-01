package org.example.agents;

import jade.core.AID;
import jade.core.Agent;
import jade.core.behaviours.Behaviour;
import jade.core.behaviours.CyclicBehaviour;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import org.example.models.AccommodationOffer;
import org.example.models.NegotiationMessage;
import org.example.models.NegotiationOutcome;
import org.example.models.TravelPlan;
import org.example.utils.DFUtils;
import org.example.utils.GuiLogBus;

import java.io.Serializable;
import java.util.List;
import java.util.UUID;

/**
 * Autonomous buyer-side NegotiationAgent.
 * 1. Registers "negotiation-service" in JADE DF and dynamically discovers accommodation sellers.
 * 2. Implements buyer-side multi-round concession algorithm (LINEAR, CONCEDER, BOULWARE).
 * 3. Executes FIPA-ACL bilateral negotiation protocol (CFP, PROPOSE, ACCEPT_PROPOSAL, REJECT_PROPOSAL, REFUSE, INFORM).
 * 4. Handles negotiation outcomes (updates TravelPlan price & status or returns NegotiationOutcome).
 */
public class NegotiationAgent extends Agent {

    public static final int MAX_ROUNDS = 5;
    private static volatile String defaultStrategy = "LINEAR";

    public static void setDefaultStrategy(String strategy) {
        if (strategy != null && !strategy.isBlank()) {
            defaultStrategy = strategy.toUpperCase();
        }
    }

    public static String getDefaultStrategy() {
        return defaultStrategy;
    }

    @Override
    protected void setup() {
        DFUtils.registerService(this, DFUtils.SERVICE_NEGOTIATION, "buyer-negotiator");
        addBehaviour(new ReceiveNegotiationTaskBehaviour());
    }

    @Override
    protected void takeDown() {
        DFUtils.deregister(this);
    }

    /**
     * Cyclic behaviour listening for negotiation requests (ACLMessage.REQUEST).
     * Supports both NegotiationOutcome tasks and TravelPlan objects.
     */
    private class ReceiveNegotiationTaskBehaviour extends CyclicBehaviour {
        @Override
        public void action() {
            MessageTemplate mt = MessageTemplate.MatchPerformative(ACLMessage.REQUEST);
            ACLMessage msg = myAgent.receive(mt);
            if (msg != null) {
                try {
                    Serializable content = msg.getContentObject();
                    TravelPlan sourcePlan = null;
                    NegotiationOutcome task;

                    if (content instanceof NegotiationOutcome no) {
                        if (no.getStrategy() == null || no.getStrategy().isBlank()) {
                            no.setStrategy(defaultStrategy);
                        }
                        task = no;
                    } else if (content instanceof TravelPlan plan) {
                        sourcePlan = plan;
                        task = NegotiationOutcome.createRequest(
                                plan.getAccommodation(),
                                plan.getAccommodation().getNightlyPriceEur(),
                                defaultStrategy
                        );
                    } else {
                        return;
                    }

                    GuiLogBus.logAcl(msg.getSender().getLocalName(), getLocalName(),
                            msg.getPerformative(), msg.getConversationId(),
                            "Negotiate price for " + task.getAccommodation().getPropertyName());

                    addBehaviour(new BuyerNegotiationBehaviour(msg, task, sourcePlan));
                } catch (Exception e) {
                    e.printStackTrace();
                }
            } else {
                block();
            }
        }
    }

    /**
     * Stateful multi-step JADE Behaviour executing buyer-side multi-round negotiation
     * and outcome handling.
     */
    private class BuyerNegotiationBehaviour extends Behaviour {
        private final ACLMessage parentRequest;
        private final NegotiationOutcome outcome;
        private final TravelPlan attachedPlan;
        private final AccommodationOffer property;
        private final String negConvId;

        private final double listedPrice;
        private final double reservationPrice; // private buyer maximum (p_r)
        private final double initialOffer;     // initial buyer offer (p_0)
        private final double beta;             // concession exponent
        private final String strategyName;

        private AID sellerAid;
        private int currentRound = 1;
        private double lastBuyerOffer;
        private double prevSellerPrice = -1.0;
        private double latestSellerPrice = -1.0;
        private int step = 0;
        private boolean finished = false;
        private long stepStartTimeMs;

        public BuyerNegotiationBehaviour(ACLMessage parentRequest, NegotiationOutcome task, TravelPlan attachedPlan) {
            this.parentRequest = parentRequest;
            this.outcome = task;
            this.attachedPlan = attachedPlan;
            this.property = task.getAccommodation();
            this.negConvId = "neg-" + property.getPropertyId() + "-" + UUID.randomUUID().toString().substring(0, 5);

            this.listedPrice = property.getNightlyPriceEur();
            this.reservationPrice = round2(Math.min(task.getMaxBuyerPriceEur(), listedPrice));
            this.initialOffer = round2(Math.min(listedPrice * 0.72, reservationPrice * 0.82));
            this.strategyName = task.getStrategy() != null ? task.getStrategy().toUpperCase() : defaultStrategy;
            this.beta = resolveBeta(this.strategyName);
        }

        private double resolveBeta(String strategy) {
            return switch (strategy) {
                case "CONCEDER" -> 0.5;
                case "BOULWARE" -> 2.0;
                default -> 1.0;
            };
        }

        /**
         * Bounded normalized concession formula:
         * p(t) = p_0 + (p_r - p_0) * ((t - 1) / (T - 1))^beta
         * combined with opponent-concession reciprocity, never exceeding reservationPrice (p_r).
         */
        private double computeBuyerOffer(int round) {
            double progress = (MAX_ROUNDS <= 1) ? 1.0 : (double) (round - 1) / (MAX_ROUNDS - 1);
            double baseOffer = initialOffer + (reservationPrice - initialOffer) * Math.pow(progress, beta);

            double reciprocalBonus = 0.0;
            if (prevSellerPrice > 0 && latestSellerPrice > 0 && latestSellerPrice < prevSellerPrice && round < MAX_ROUNDS) {
                double sellerDrop = prevSellerPrice - latestSellerPrice;
                reciprocalBonus = Math.min(sellerDrop * 0.15, (reservationPrice - baseOffer) * 0.25);
            }

            double candidate = Math.max(lastBuyerOffer, baseOffer + reciprocalBonus);
            return round2(Math.min(reservationPrice, candidate));
        }

        private AID resolveSellerAid() {
            List<AID> sellers = DFUtils.discoverAgents(myAgent, DFUtils.SERVICE_ACCOMMODATION);
            if (property.getProviderAgentName() != null) {
                for (AID aid : sellers) {
                    if (aid.getLocalName().equals(property.getProviderAgentName())) {
                        return aid;
                    }
                }
            }
            return sellers.isEmpty() ? null : sellers.get(0);
        }

        @Override
        public void action() {
            switch (step) {
                case 0 -> initiateNegotiation();
                case 1 -> handleSellerResponse();
                case 2 -> waitForConfirmation();
                case 3 -> handleAndSendOutcome();
            }
        }

        private void initiateNegotiation() {
            sellerAid = resolveSellerAid();
            if (sellerAid == null) {
                failNegotiation("No accommodation seller registered in DF", 0);
                return;
            }

            currentRound = 1;
            lastBuyerOffer = computeBuyerOffer(currentRound);

            NegotiationMessage cfpPayload = new NegotiationMessage(
                    property.getPropertyId(), property.getPropertyName(),
                    currentRound, MAX_ROUNDS, lastBuyerOffer, strategyName,
                    "Initial CFP offer (" + strategyName + ")"
            );

            sendNegotiationAcl(ACLMessage.CFP, cfpPayload,
                    String.format("Round %d/%d CFP initial offer €%.2f", currentRound, MAX_ROUNDS, lastBuyerOffer));
            GuiLogBus.logNegotiationStep(property.getPropertyName(), currentRound, MAX_ROUNDS,
                    "Buyer (" + getLocalName() + ")", "CFP (Initial Offer)", lastBuyerOffer,
                    String.format("Listed: €%.2f | Limit: €%.2f | Strategy: %s", listedPrice, reservationPrice, strategyName));

            stepStartTimeMs = System.currentTimeMillis();
            step = 1;
        }

        private void handleSellerResponse() {
            MessageTemplate mt = MessageTemplate.MatchConversationId(negConvId);
            ACLMessage reply = myAgent.receive(mt);

            if (reply == null) {
                if (System.currentTimeMillis() - stepStartTimeMs > 5000) {
                    failNegotiation("Timeout waiting for seller response", currentRound);
                } else {
                    block(200);
                }
                return;
            }

            try {
                NegotiationMessage sellerMsg = (NegotiationMessage) reply.getContentObject();
                int perf = reply.getPerformative();

                GuiLogBus.logAcl(reply.getSender().getLocalName(), getLocalName(), perf, negConvId,
                        String.format("%s @ €%.2f (%s)", property.getPropertyName(),
                                sellerMsg.getProposedPriceEur(), sellerMsg.getNote()));

                if (perf == ACLMessage.REFUSE) {
                    GuiLogBus.logNegotiationStep(property.getPropertyName(), currentRound, MAX_ROUNDS,
                            "Seller (" + reply.getSender().getLocalName() + ")", "REFUSE",
                            listedPrice, sellerMsg.getNote());
                    failNegotiation("Seller refused negotiation: " + sellerMsg.getNote(), currentRound);
                    return;
                }

                if (perf == ACLMessage.REJECT_PROPOSAL) {
                    GuiLogBus.logNegotiationStep(property.getPropertyName(), currentRound, MAX_ROUNDS,
                            "Seller (" + reply.getSender().getLocalName() + ")", "REJECT_PROPOSAL",
                            sellerMsg.getProposedPriceEur(), sellerMsg.getNote());
                    failNegotiation("Seller rejected proposal: " + sellerMsg.getNote(), currentRound);
                    return;
                }

                if (perf == ACLMessage.ACCEPT_PROPOSAL) {
                    double agreedPrice = sellerMsg.getProposedPriceEur();
                    GuiLogBus.logNegotiationStep(property.getPropertyName(), currentRound, MAX_ROUNDS,
                            "Seller (" + reply.getSender().getLocalName() + ")", "ACCEPT_PROPOSAL",
                            agreedPrice, "Seller accepted buyer's offer");
                    succeedNegotiation(agreedPrice, currentRound,
                            String.format("Agreed at €%.2f in round %d", agreedPrice, currentRound));
                    return;
                }

                if (perf == ACLMessage.PROPOSE) {
                    prevSellerPrice = latestSellerPrice;
                    latestSellerPrice = sellerMsg.getProposedPriceEur();

                    GuiLogBus.logNegotiationStep(property.getPropertyName(), currentRound, MAX_ROUNDS,
                            "Seller (" + reply.getSender().getLocalName() + ")", "PROPOSE (Counteroffer)",
                            latestSellerPrice, sellerMsg.getNote());

                    int nextRound = currentRound + 1;
                    double nextBuyerTarget = (nextRound <= MAX_ROUNDS)
                            ? computeBuyerOffer(nextRound)
                            : reservationPrice;

                    // Accept if seller's counteroffer meets buyer's planned target and reservation price
                    if (latestSellerPrice <= nextBuyerTarget && latestSellerPrice <= reservationPrice) {
                        NegotiationMessage acceptMsg = new NegotiationMessage(
                                property.getPropertyId(), property.getPropertyName(),
                                currentRound, MAX_ROUNDS, latestSellerPrice, strategyName,
                                "Buyer accepts seller counteroffer"
                        );
                        sendNegotiationAcl(ACLMessage.ACCEPT_PROPOSAL, acceptMsg,
                                String.format("Accepting €%.2f in round %d", latestSellerPrice, currentRound));
                        GuiLogBus.logNegotiationStep(property.getPropertyName(), currentRound, MAX_ROUNDS,
                                "Buyer (" + getLocalName() + ")", "ACCEPT_PROPOSAL",
                                latestSellerPrice, "Counteroffer meets buyer threshold");

                        stepStartTimeMs = System.currentTimeMillis();
                        step = 2;
                        return;
                    }

                    // At deadline: accept if within reservation limit, otherwise reject & withdraw
                    if (currentRound >= MAX_ROUNDS) {
                        if (latestSellerPrice <= reservationPrice) {
                            NegotiationMessage acceptMsg = new NegotiationMessage(
                                    property.getPropertyId(), property.getPropertyName(),
                                    currentRound, MAX_ROUNDS, latestSellerPrice, strategyName,
                                    "Buyer accepts at deadline within reservation value"
                            );
                            sendNegotiationAcl(ACLMessage.ACCEPT_PROPOSAL, acceptMsg,
                                    String.format("Deadline accept €%.2f", latestSellerPrice));
                            GuiLogBus.logNegotiationStep(property.getPropertyName(), currentRound, MAX_ROUNDS,
                                    "Buyer (" + getLocalName() + ")", "ACCEPT_PROPOSAL",
                                    latestSellerPrice, "Accepted within reservation limit at final round");

                            stepStartTimeMs = System.currentTimeMillis();
                            step = 2;
                        } else {
                            NegotiationMessage rejectMsg = new NegotiationMessage(
                                    property.getPropertyId(), property.getPropertyName(),
                                    currentRound, MAX_ROUNDS, latestSellerPrice, strategyName,
                                    "Offer exceeds buyer reservation value at deadline"
                            );
                            sendNegotiationAcl(ACLMessage.REJECT_PROPOSAL, rejectMsg,
                                    String.format("Rejecting €%.2f (> limit €%.2f)", latestSellerPrice, reservationPrice));
                            GuiLogBus.logNegotiationStep(property.getPropertyName(), currentRound, MAX_ROUNDS,
                                    "Buyer (" + getLocalName() + ")", "REJECT_PROPOSAL",
                                    latestSellerPrice,
                                    String.format("Disagreement: €%.2f > limit €%.2f", latestSellerPrice, reservationPrice));

                            failNegotiation(String.format("No agreement after %d rounds", MAX_ROUNDS), currentRound);
                        }
                        return;
                    }

                    // Advance round and send buyer counteroffer via PROPOSE
                    currentRound = nextRound;
                    lastBuyerOffer = nextBuyerTarget;

                    NegotiationMessage counterMsg = new NegotiationMessage(
                            property.getPropertyId(), property.getPropertyName(),
                            currentRound, MAX_ROUNDS, lastBuyerOffer, strategyName,
                            String.format("Buyer round %d counteroffer (%s)", currentRound, strategyName)
                    );
                    sendNegotiationAcl(ACLMessage.PROPOSE, counterMsg,
                            String.format("Round %d/%d PROPOSE €%.2f", currentRound, MAX_ROUNDS, lastBuyerOffer));
                    GuiLogBus.logNegotiationStep(property.getPropertyName(), currentRound, MAX_ROUNDS,
                            "Buyer (" + getLocalName() + ")", "PROPOSE (Counteroffer)",
                            lastBuyerOffer, String.format("Concession round %d/%d", currentRound, MAX_ROUNDS));

                    stepStartTimeMs = System.currentTimeMillis();
                }
            } catch (Exception e) {
                e.printStackTrace();
                failNegotiation("Protocol error: " + e.getMessage(), currentRound);
            }
        }

        private void waitForConfirmation() {
            MessageTemplate mt = MessageTemplate.and(
                    MessageTemplate.MatchConversationId(negConvId),
                    MessageTemplate.MatchPerformative(ACLMessage.INFORM)
            );
            ACLMessage confirm = myAgent.receive(mt);
            if (confirm == null) {
                if (System.currentTimeMillis() - stepStartTimeMs > 3000) {
                    succeedNegotiation(latestSellerPrice, currentRound,
                            String.format("Agreed at €%.2f in round %d", latestSellerPrice, currentRound));
                } else {
                    block(200);
                }
                return;
            }

            try {
                NegotiationMessage confirmed = (NegotiationMessage) confirm.getContentObject();
                GuiLogBus.logAcl(confirm.getSender().getLocalName(), getLocalName(),
                        confirm.getPerformative(), negConvId,
                        "Confirmed agreed price €" + String.format("%.2f", confirmed.getProposedPriceEur()));
                GuiLogBus.logNegotiationStep(property.getPropertyName(), currentRound, MAX_ROUNDS,
                        "Seller (" + confirm.getSender().getLocalName() + ")", "INFORM (Confirmed)",
                        confirmed.getProposedPriceEur(), confirmed.getNote());

                succeedNegotiation(confirmed.getProposedPriceEur(), currentRound,
                        String.format("Agreed at €%.2f (was €%.2f) in %d round(s)",
                                confirmed.getProposedPriceEur(), listedPrice, currentRound));
            } catch (Exception e) {
                succeedNegotiation(latestSellerPrice, currentRound,
                        String.format("Agreed at €%.2f in round %d", latestSellerPrice, currentRound));
            }
        }

        private void sendNegotiationAcl(int performative, NegotiationMessage payload, String logSummary) {
            try {
                ACLMessage msg = new ACLMessage(performative);
                msg.addReceiver(sellerAid);
                msg.setConversationId(negConvId);
                msg.setProtocol("fipa-bilateral-negotiation");
                msg.setContentObject(payload);
                myAgent.send(msg);
                GuiLogBus.logAcl(getLocalName(), sellerAid.getLocalName(), performative, negConvId,
                        property.getPropertyName() + " -> " + logSummary);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        private void succeedNegotiation(double agreedPrice, int rounds, String summary) {
            outcome.setAgreed(true);
            outcome.setFinalPriceEur(round2(agreedPrice));
            outcome.setRoundsUsed(rounds);
            outcome.setSummary(summary);
            step = 3;
        }

        private void failNegotiation(String reason, int rounds) {
            outcome.setAgreed(false);
            outcome.setFinalPriceEur(listedPrice);
            outcome.setRoundsUsed(rounds);
            outcome.setSummary(reason);
            step = 3;
        }

        /**
         * Negotiation outcome handling: updates TravelPlan if provided, and sends INFORM
         * (on agreement) or FAILURE / INFORM (with agreed=false) back to the requesting agent.
         */
        private void handleAndSendOutcome() {
            try {
                ACLMessage reply = parentRequest.createReply();
                reply.setPerformative(ACLMessage.INFORM);

                if (attachedPlan != null) {
                    applyOutcomeToPlan(attachedPlan, outcome);
                    reply.setContentObject(attachedPlan);
                } else {
                    reply.setContentObject(outcome);
                }

                myAgent.send(reply);
                GuiLogBus.logAcl(getLocalName(), parentRequest.getSender().getLocalName(),
                        reply.getPerformative(), parentRequest.getConversationId(),
                        "Outcome for " + property.getPropertyName() + ": " + outcome.getSummary());
            } catch (Exception e) {
                e.printStackTrace();
            }
            finished = true;
        }

        @Override
        public boolean done() {
            return finished;
        }
    }

    /**
     * Applies a NegotiationOutcome onto a TravelPlan (updates nightly price, negotiated flag, and total price).
     */
    public static void applyOutcomeToPlan(TravelPlan plan, NegotiationOutcome outcome) {
        if (plan == null || outcome == null) {
            return;
        }
        if (outcome.isAgreed() && plan.getAccommodation() != null) {
            plan.getAccommodation().setNightlyPriceEur(outcome.getFinalPriceEur());
            plan.setNegotiated(true);
            plan.recalculateTotalPrice();
        } else {
            plan.setNegotiated(false);
            plan.recalculateTotalPrice();
        }
    }

    private static double round2(double val) {
        return Math.round(val * 100.0) / 100.0;
    }
}
