package org.example.agents;

import org.example.models.*;
import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;

import java.util.ArrayList;
import java.util.List;

public class PlannerAgent extends Agent {

    @Override
    protected void setup() {
        System.out.println(getLocalName() + " ready.");

        addBehaviour(new CyclicBehaviour(this) {
            @Override
            public void action() {
                ACLMessage msg = receive(MessageTemplate.MatchPerformative(ACLMessage.REQUEST));
                if (msg != null) {
                    try {
                        // UserAgent: receive TravelRequest
                        TravelRequest req = (TravelRequest) msg.getContentObject();
                        System.out.println(getLocalName() + " received REQUEST from " + msg.getSender().getLocalName());

                        // TransportAgent: request and receive transport offers
                        ACLMessage tReq = new ACLMessage(ACLMessage.REQUEST);
                        tReq.addReceiver(new jade.core.AID("transportAgent1", jade.core.AID.ISLOCALNAME));
                        tReq.setContentObject(req);
                        send(tReq);
                        System.out.println(getLocalName() + " sent REQUEST to transportAgent1.");

                        ACLMessage tReply = blockingReceive(
                                MessageTemplate.and(
                                        MessageTemplate.MatchPerformative(ACLMessage.INFORM),
                                        MessageTemplate.MatchSender(new jade.core.AID("transportAgent1", jade.core.AID.ISLOCALNAME))
                                ), 2000);

                        List<TransportOffer> transportOffers;
                        if (tReply != null) {
                            transportOffers = (List<TransportOffer>) tReply.getContentObject();
                            System.out.println(getLocalName() + " received INFORM from " + tReply.getSender().getLocalName()
                                    + " with " + transportOffers.size() + " offer(s).");
                        } else {
                            transportOffers = List.of();
                            System.out.println(getLocalName() + " did not receive INFORM from transportAgent1.");
                        }

                        // AccommodationAgent: request and receive accommodation offers
                        ACLMessage aReq = new ACLMessage(ACLMessage.REQUEST);
                        aReq.addReceiver(new jade.core.AID("accommodationAgent1", jade.core.AID.ISLOCALNAME));
                        aReq.setContentObject(req);
                        send(aReq);
                        System.out.println(getLocalName() + " sent REQUEST to accommodationAgent1.");

                        ACLMessage aReply = blockingReceive(
                                MessageTemplate.and(
                                        MessageTemplate.MatchPerformative(ACLMessage.INFORM),
                                        MessageTemplate.MatchSender(new jade.core.AID("accommodationAgent1", jade.core.AID.ISLOCALNAME))
                                ), 2000);

                        List<AccommodationOffer> accommodationOffers;
                        if (aReply != null) {
                            accommodationOffers = (List<AccommodationOffer>) aReply.getContentObject();
                            System.out.println(getLocalName() + " received INFORM from " + aReply.getSender().getLocalName()
                                    + " with " + accommodationOffers.size() + " offer(s).");
                        } else {
                            accommodationOffers = List.of();
                            System.out.println(getLocalName() + " did not receive INFORM from accommodationAgent1.");
                        }

                        // Build TravelPlans
                        List<TravelPlan> plans = new ArrayList<>();
                        if (req.getNights() > 0) {
                            for (TransportOffer t : transportOffers) {
                                for (AccommodationOffer hotel : accommodationOffers) {
                                    TravelPlan plan = new TravelPlan(t, hotel, req.getNights());
                                    if (plan.getTotalPriceEur() <= req.getTotalMaxBudget()) {
                                        plans.add(plan);
                                    }
                                }
                            }
                        }

                        //NegotiationAgent: negotiate first plan
                        if (!plans.isEmpty()) {
                            ACLMessage nReq = new ACLMessage(ACLMessage.REQUEST);
                            nReq.addReceiver(new jade.core.AID("negotiationAgent", jade.core.AID.ISLOCALNAME));
                            nReq.setContentObject(plans.get(0));
                            send(nReq);
                            System.out.println(getLocalName() + " sent REQUEST to negotiationAgent.");

                            ACLMessage nReply = blockingReceive(
                                    MessageTemplate.and(
                                            MessageTemplate.MatchPerformative(ACLMessage.INFORM),
                                            MessageTemplate.MatchSender(new jade.core.AID("negotiationAgent", jade.core.AID.ISLOCALNAME))
                                    ), 6000);

                            if (nReply != null) {
                                TravelPlan negotiatedPlan = (TravelPlan) nReply.getContentObject();
                                plans.set(0, negotiatedPlan);
                                System.out.println(getLocalName() + " received INFORM from " + nReply.getSender().getLocalName()
                                        + " (negotiated=" + negotiatedPlan.isNegotiated() + ").");
                            } else {
                                System.out.println(getLocalName() + " did not receive INFORM from negotiationAgent.");
                            }
                        }

                        //UserAgent: send TravelPlans
                        ACLMessage reply = msg.createReply();
                        reply.setPerformative(ACLMessage.INFORM);
                        reply.setContentObject(new ArrayList<>(plans));
                        send(reply);
                        System.out.println(getLocalName() + " sent INFORM back to " + msg.getSender().getLocalName());

                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                } else {
                    block();
                }
            }
        });
    }
}