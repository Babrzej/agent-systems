package org.example.agents;

import jade.core.AID;
import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.domain.DFService;
import jade.domain.FIPAAgentManagement.DFAgentDescription;
import jade.domain.FIPAAgentManagement.ServiceDescription;
import jade.domain.FIPAException;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import org.example.models.TravelPlan;

public class NegotiationAgent extends Agent {
    private static final int MAX_ROUNDS = 3;

    @Override
    protected void setup() {
        ServiceDescription sd = new ServiceDescription();
        sd.setType("negotiation-service");
        sd.setName("price-negotiation");
        DFAgentDescription dfd = new DFAgentDescription();
        dfd.setName(getAID());
        dfd.addServices(sd);
        try {
            DFService.register(this, dfd);
        } catch (FIPAException e) {
            e.printStackTrace();
        }
        System.out.println(getLocalName() + " ready.");

        addBehaviour(new CyclicBehaviour(this) {
            @Override
            public void action() {
                ACLMessage msg = receive(MessageTemplate.MatchPerformative(ACLMessage.REQUEST));
                if (msg != null) {
                    try {
                        System.out.println(getLocalName() + " received REQUEST from " + msg.getSender().getLocalName());
                        TravelPlan plan = (TravelPlan) msg.getContentObject();
                        negotiatePlan(plan);
                        ACLMessage reply = msg.createReply();
                        reply.setPerformative(ACLMessage.INFORM);
                        reply.setContentObject(plan);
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

    private void negotiatePlan(TravelPlan plan) {
        double basePrice = plan.getAccommodation().getNightlyPriceEur();
        AID seller = new AID("accommodationAgent1", AID.ISLOCALNAME);

        for (int round = 1; round <= MAX_ROUNDS; round++) {
            double offer = basePrice * (0.80 + 0.05 * (round - 1));
            ACLMessage req = new ACLMessage(round == 1 ? ACLMessage.CFP : ACLMessage.PROPOSE);
            req.addReceiver(seller);
            req.setContent(String.valueOf(offer));
            send(req);
            System.out.println(getLocalName() + " sent " + ACLMessage.getPerformative(req.getPerformative())
                    + " to " + seller.getLocalName() + " (offer: " + offer + ").");

            ACLMessage resp = blockingReceive(MessageTemplate.MatchSender(seller), 1500);
            if (resp == null) {
                System.out.println(getLocalName() + " did not receive response from " + seller.getLocalName() + ".");
                break;
            }
            System.out.println(getLocalName() + " received " + ACLMessage.getPerformative(resp.getPerformative())
                    + " from " + resp.getSender().getLocalName());
            if (resp.getPerformative() != ACLMessage.PROPOSE) break;

            double sellerPrice = Double.parseDouble(resp.getContent().trim());
            if (sellerPrice < basePrice && (sellerPrice <= offer || round == MAX_ROUNDS)) {
                ACLMessage accept = resp.createReply();
                accept.setPerformative(ACLMessage.ACCEPT_PROPOSAL);
                send(accept);
                System.out.println(getLocalName() + " sent ACCEPT_PROPOSAL to " + seller.getLocalName()
                        + " (price: " + sellerPrice + ").");
                plan.getAccommodation().setNightlyPriceEur(sellerPrice);
                plan.setNegotiated(true);
                plan.recalculateTotalPrice();
                break;
            }
        }
    }
}
