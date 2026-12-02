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
                        TravelRequest req = (TravelRequest) msg.getContentObject();
                        System.out.println(getLocalName() + " received REQUEST from " + msg.getSender().getLocalName());

                        ACLMessage tReq = new ACLMessage(ACLMessage.REQUEST);
                        tReq.addReceiver(new jade.core.AID("transportAgent1", jade.core.AID.ISLOCALNAME));
                        tReq.setContentObject(req);
                        send(tReq);

                        ACLMessage tReply = blockingReceive(
                                MessageTemplate.and(
                                        MessageTemplate.MatchPerformative(ACLMessage.INFORM),
                                        MessageTemplate.MatchSender(new jade.core.AID("transportAgent1", jade.core.AID.ISLOCALNAME))
                                ), 2000);

                        List<TransportOffer> transportOffers = (tReply != null)
                                ? (List<TransportOffer>) tReply.getContentObject()
                                : List.of();

                        AccommodationOffer hotel = new AccommodationOffer(
                                "H01", "Central Hotel", req.getDestination(), 4, 8.7, 1.2, 95.0);

                        List<TravelPlan> plans = new ArrayList<>();
                        if (hotel.getNightlyPriceEur() <= req.getMaxHotelPerNightEur()) {
                            for (TransportOffer t : transportOffers) {
                                plans.add(new TravelPlan(t, hotel, req.getNights()));
                            }
                        }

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

    private List<TravelPlan> buildPreliminaryPlans(TravelRequest req) {
        List<TravelPlan> feasible = new ArrayList<>();

        // Sample offers matching CSV structure for Checkpoint 1 demo
        TransportOffer t = new TransportOffer("T001", "TRAIN", "InterCity", req.getOrigin(), req.getDestination(), 160, 65.0);
        AccommodationOffer a = new AccommodationOffer("H001", "Central Hotel", req.getDestination(), 4, 8.4, 1.5, 95.0);

        TravelPlan plan = new TravelPlan(t, a, req.getNights());

        // Initial budget & duration constraint validation
        if (req.getNights() > 0
                && t.getPriceEur() <= req.getMaxTransportEur()
                && a.getNightlyPriceEur() <= req.getMaxHotelPerNightEur()
                && plan.getTotalPriceEur() <= req.getTotalMaxBudget()) {
            feasible.add(plan);
        }
        return feasible;
    }
}