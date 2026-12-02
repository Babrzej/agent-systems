package org.example.agents;

import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import jade.lang.acl.UnreadableException;
import org.example.models.AccommodationOffer;
import org.example.models.TravelRequest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class AccomodationAgent extends Agent {

    private List<AccommodationOffer> offers;

    @Override
    protected void setup() {
        offers = sampleOffers();
        System.out.println(getLocalName() + " ready.");

        addBehaviour(new CyclicBehaviour(this) {
            @Override
            public void action() {
                ACLMessage msg = receive();
                if (msg == null) {
                    block();
                    return;
                }
                if (msg.getPerformative() == ACLMessage.REQUEST) {
                    handleRequest(msg);
                } else if (msg.getPerformative() == ACLMessage.CFP || msg.getPerformative() == ACLMessage.PROPOSE) {
                    handleNegotiation(msg);
                } else if (msg.getPerformative() == ACLMessage.ACCEPT_PROPOSAL) {
                    System.out.println(getLocalName() + " received ACCEPT_PROPOSAL from " + msg.getSender().getLocalName());
                }
            }
        });
    }

    private void handleNegotiation(ACLMessage msg) {
        System.out.println(getLocalName() + " received " + ACLMessage.getPerformative(msg.getPerformative())
                + " from " + msg.getSender().getLocalName() + " (offer: " + msg.getContent() + ").");
        try {
            double buyerOffer = Double.parseDouble(msg.getContent().trim());
            double counterPrice = Math.round(buyerOffer * 1.08 * 100.0) / 100.0;
            ACLMessage reply = msg.createReply();
            reply.setPerformative(ACLMessage.PROPOSE);
            reply.setContent(String.valueOf(counterPrice));
            send(reply);
            System.out.println(getLocalName() + " sent PROPOSE back to " + msg.getSender().getLocalName()
                    + " (price: " + counterPrice + ").");
        } catch (Exception ex) {
            System.err.println(getLocalName() + ": invalid negotiation offer: " + ex.getMessage());
        }
    }

    private void handleRequest(ACLMessage request) {
        System.out.println(getLocalName() + " received REQUEST from " + request.getSender().getLocalName());
        ACLMessage reply = request.createReply();
        try {
            TravelRequest travelRequest = readObjectRequest(request);
            List<AccommodationOffer> matches;

            if (travelRequest != null) {
                matches = filterOffers(
                        travelRequest.getDestination(),
                        travelRequest.getMaxHotelPerNightEur(),
                        travelRequest.getMinHotelRating(),
                        travelRequest.getMaxCenterDistanceKm()
                );
                reply.setPerformative(ACLMessage.INFORM);
                reply.setContentObject(new ArrayList<>(matches));
            } else {
                String[] parts = request.getContent() == null
                        ? new String[0] : request.getContent().split(";", -1);
                if (parts.length != 4) {
                    throw new IllegalArgumentException(
                            "Expected: City;MaxPriceEur;MinRating;MaxDistanceKm "
                                    + "(example: Warsaw;199.25;7.8;4.9)");
                }
                String city = parts[0].trim();
                double maxPrice = Double.parseDouble(parts[1].trim());
                double minRating = Double.parseDouble(parts[2].trim());
                double maxDistance = Double.parseDouble(parts[3].trim());
                matches = filterOffers(city, maxPrice, minRating, maxDistance);
                reply.setPerformative(ACLMessage.INFORM);
                reply.setContent(formatTextResult(city, matches));
            }

            send(reply);
            System.out.println(getLocalName() + " sent INFORM back to " + request.getSender().getLocalName()
                    + " with " + matches.size() + " hotel(s).");
        } catch (Exception ex) {
            reply.setPerformative(ACLMessage.FAILURE);
            reply.setContent("Accommodation search failed: " + ex.getMessage());
            send(reply);
            System.out.println(getLocalName() + " sent FAILURE back to " + request.getSender().getLocalName());
            System.err.println(getLocalName() + ": " + ex.getMessage());
        }
    }

    private TravelRequest readObjectRequest(ACLMessage request) {
        try {
            Object content = request.getContentObject();
            return content instanceof TravelRequest ? (TravelRequest) content : null;
        } catch (UnreadableException ex) {
            return null;
        }
    }

    private List<AccommodationOffer> filterOffers(
            String city, double maxPrice, double minRating, double maxDistance) {
        if (city == null || city.isBlank() || maxPrice < 0 || minRating < 0 || maxDistance < 0) {
            throw new IllegalArgumentException("Invalid accommodation search criteria");
        }

        List<AccommodationOffer> result = new ArrayList<>();
        for (AccommodationOffer offer : offers) {
            if (offer.getCity().equalsIgnoreCase(city.trim())
                    && offer.getNightlyPriceEur() <= maxPrice
                    && offer.getRating() >= minRating
                    && (maxDistance == 0 || offer.getDistanceCenterKm() <= maxDistance)) {
                result.add(offer);
            }
        }
        result.sort(Comparator.comparingDouble(AccommodationOffer::getNightlyPriceEur));
        return result;
    }

    private String formatTextResult(String city, List<AccommodationOffer> matches) {
        StringBuilder text = new StringBuilder("Hotels in ")
                .append(city).append(": ").append(matches.size()).append(" result(s)");
        for (AccommodationOffer hotel : matches) {
            text.append(String.format(Locale.US, "%n- %s | EUR %.2f/night | rating %.1f | %.1f km",
                    hotel.getPropertyName(), hotel.getNightlyPriceEur(),
                    hotel.getRating(), hotel.getDistanceCenterKm()));
        }
        return text.toString();
    }

    // demo dataset
    private List<AccommodationOffer> sampleOffers() {
        return List.of(
                new AccommodationOffer("H0007", getLocalName(), "Royal Lodge 007", "Warsaw", "Poland",
                        "hotel", 3, 8.5, 4.7, 69.42, false, false, true, 2, false, 0),
                new AccommodationOffer("H0093", getLocalName(), "Canal Stay 093", "Warsaw", "Poland",
                        "hotel", 2, 9.1, 0.4, 73.66, false, true, true, 2, true, 10),
                new AccommodationOffer("H0346", getLocalName(), "Green Stay 346", "Warsaw", "Poland",
                        "hotel", 2, 9.0, 2.6, 42.79, false, false, true, 4, true, 5)
        );
    }
}
