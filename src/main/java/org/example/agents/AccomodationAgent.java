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

/**
 * Minimal, standalone accommodation provider for the first checkpoint.
 *
 * Supports two request formats:
 * 1. Serialized TravelRequest (for a future connection to PlannerAgent).
 * 2. Text: "Warsaw;199.25;7.8;4.9" (for testing in JADE Dummy Agent).
 *
 * This agent does not require changes in Main, PlannerAgent or the GUI.
 */
public class AccomodationAgent extends Agent {

    private List<AccommodationOffer> offers;

    @Override
    protected void setup() {
        offers = sampleOffers();
        System.out.println(getLocalName() + " ready (" + offers.size() + " sample hotels).");

        addBehaviour(new CyclicBehaviour(this) {
            @Override
            public void action() {
                ACLMessage request = receive(MessageTemplate.MatchPerformative(ACLMessage.REQUEST));
                if (request == null) {
                    block();
                    return;
                }
                handleRequest(request);
            }
        });
    }

    private void handleRequest(ACLMessage request) {
        ACLMessage reply = request.createReply();
        try {
            TravelRequest travelRequest = readObjectRequest(request);
            List<AccommodationOffer> matches;

            if (travelRequest != null) {
                // Production-style message: return serializable Java objects.
                matches = filterOffers(
                        travelRequest.getDestination(),
                        travelRequest.getMaxHotelPerNightEur(),
                        travelRequest.getMinHotelRating(),
                        travelRequest.getMaxCenterDistanceKm()
                );
                reply.setPerformative(ACLMessage.INFORM);
                reply.setContentObject(new ArrayList<>(matches));
            } else {
                // Easy manual test from JADE's built-in Dummy Agent.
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
            System.out.printf("%s: REQUEST from %s -> %d hotel(s), INFORM sent.%n",
                    getLocalName(), request.getSender().getLocalName(), matches.size());
        } catch (Exception ex) {
            reply.setPerformative(ACLMessage.FAILURE);
            reply.setContent("Accommodation search failed: " + ex.getMessage());
            send(reply);
            System.err.println(getLocalName() + ": " + ex.getMessage());
        }
    }

    private TravelRequest readObjectRequest(ACLMessage request) {
        try {
            Object content = request.getContentObject();
            return content instanceof TravelRequest ? (TravelRequest) content : null;
        } catch (UnreadableException ex) {
            // A plain-text request from Dummy Agent is expected during manual testing.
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

    // Small demo dataset: records copied from the team's accommodation CSV.
    // Future checkpoint: replace with CSV loading, keeping the ACL interface unchanged.
    private List<AccommodationOffer> sampleOffers() {
        return List.of(
                new AccommodationOffer("H0007", getLocalName(), "Royal Lodge 007", "Warsaw", "Poland",
                        "hotel", 3, 8.5, 4.7, 69.42, false, false, true, 2, false, 0),
                new AccommodationOffer("H0093", getLocalName(), "Canal Stay 093", "Warsaw", "Poland",
                        "hotel", 2, 9.1, 0.4, 73.66, false, true, true, 2, true, 10),
                new AccommodationOffer("H0346", getLocalName(), "Green Stay 346", "Warsaw", "Poland",
                        "hotel", 2, 9.0, 2.6, 42.79, false, false, true, 4, true, 5),
                new AccommodationOffer("H0003", getLocalName(), "Central Rooms 003", "Krakow", "Poland",
                        "apartment", 4, 9.1, 2.0, 90.25, false, true, true, 4, true, 15),
                new AccommodationOffer("H0006", getLocalName(), "Central Stay 006", "Gdansk", "Poland",
                        "hostel", 5, 7.2, 1.1, 164.69, true, false, true, 2, true, 20),
                new AccommodationOffer("H0005", getLocalName(), "Smart Stay 005", "Rome", "Italy",
                        "hotel", 5, 9.1, 1.5, 140.24, false, true, true, 2, true, 20)
        );
    }
}
