package org.example.agents;

import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import org.example.models.TransportOffer;
import org.example.models.TravelRequest;

import java.util.ArrayList;
import java.util.List;

public class TransportAgent extends Agent {

    @Override
    protected void setup() {
        System.out.println(getLocalName() + " ready.");

        addBehaviour(new CyclicBehaviour() {
            @Override
            public void action() {
                ACLMessage msg = receive(MessageTemplate.MatchPerformative(ACLMessage.REQUEST));
                if (msg != null) {
                    try {
                        TravelRequest req = (TravelRequest) msg.getContentObject();
                        System.out.println(getLocalName() + " received REQUEST from " + msg.getSender().getLocalName());
                        List<TransportOffer> matches = filterOffers(req);


                        ACLMessage reply = msg.createReply();
                        reply.setPerformative(ACLMessage.INFORM);
                        reply.setContentObject(new ArrayList<>(matches));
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

    private List<TransportOffer> filterOffers(TravelRequest req) {
        List<TransportOffer> catalog = List.of(
                new TransportOffer("T01", "TRAIN", "InterCity", "Krakow", "Warsaw", 160, 65.0),
                new TransportOffer("T02", "BUS", "FlixBus", "Krakow", "Warsaw", 270, 22.5),
                new TransportOffer("T03", "FLIGHT", "LOT", "Krakow", "Warsaw", 55, 140.0)
        );

        List<TransportOffer> result = new ArrayList<>();
        for (TransportOffer offer : catalog) {
            if (offer.getOriginCity().equalsIgnoreCase(req.getOrigin())
                    && offer.getDestinationCity().equalsIgnoreCase(req.getDestination())
                    && offer.getPriceEur() <= req.getMaxTransportEur()) {
                result.add(offer);
            }
        }
        return result;
    }
}