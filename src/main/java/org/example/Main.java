package org.example;

import jade.core.Profile;
import jade.core.ProfileImpl;
import jade.core.Runtime;
import jade.wrapper.AgentContainer;
import jade.wrapper.StaleProxyException;

public class Main {
    public static void main(String[] args) {
        Runtime rt = Runtime.instance();

        Profile profile = new ProfileImpl();
        profile.setParameter(Profile.MAIN_HOST, "localhost");

        AgentContainer mainContainer = rt.createMainContainer(profile);

        try {
            mainContainer.createNewAgent("plannerAgent", "org.example.agents.PlannerAgent", null).start();
            mainContainer.createNewAgent("userAgent", "org.example.agents.UserAgent", null).start();
            mainContainer.createNewAgent("transportAgent1", "org.example.agents.TransportAgent", null).start();
            mainContainer.createNewAgent("accommodationAgent1", "org.example.agents.AccomodationAgent", null).start();
            mainContainer.createNewAgent("negotiationAgent", "org.example.agents.NegotiationAgent", null).start();

        } catch (StaleProxyException e) {
            e.printStackTrace();
        }
    }
}
