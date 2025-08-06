package org.example;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.http.io.entity.EntityUtils;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

public class Main {

    private static final String BASE_URL = "https://leonbets.com/api-2/betline";
    private static final List<String> TARGET_SPORTS = List.of("Football", "Tennis", "Hockey", "Basketball");

    private static final ObjectMapper mapper = new ObjectMapper();
    private static final ExecutorService executor = Executors.newFixedThreadPool(3);

    public static void main(String[] args) throws Exception {
        JsonNode sports = fetchJson(BASE_URL + "/sports?ctag=en-US&flags=urlv2");

        List<CompletableFuture<Void>> futures = new ArrayList<>();

        for (JsonNode sportNode : sports) {
            String sportName = sportNode.get("name").asText();
            if (!TARGET_SPORTS.contains(sportName)) continue;

            JsonNode regions = sportNode.get("regions");
            for (JsonNode region : regions) {
                for (JsonNode league : region.get("leagues")) {
                    if (!league.has("top") || !league.get("top").asBoolean()) continue;

                    long leagueId = league.get("id").asLong();
                    String leagueName = league.get("name").asText();

                    CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                        try {
                            processLeague(sportName, leagueName, leagueId);
                        } catch (Exception e) {
                            System.err.printf("Error in league [%s]: %s%n", leagueName, e.getMessage());
                        }
                    }, executor);

                    futures.add(future);
                }
            }
        }

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
        executor.shutdown();
    }

    private static void processLeague(String sport, String league, long leagueId) throws Exception {
        String url = BASE_URL + "/changes/all?ctag=en-US&vtag=9c2cd386-31e1-4ce9-a140-28e9b63a9300&league_id=" + leagueId + "&hideClosed=true&flags=reg,urlv2,mm2,rrc,nodup";

        JsonNode response = fetchJson(url);
        JsonNode matches = response.get("data");
        if (matches == null || matches.isEmpty()) return;

        for (int i = 0; i < Math.min(2, matches.size()); i++) {
            JsonNode match = matches.get(i);
            long matchId = match.get("id").asLong();
            String matchName = match.get("name").asText();

            long kickoff = match.get("kickoff").asLong();
            String kickoffTime = Instant.ofEpochMilli(kickoff)
                    .atZone(ZoneOffset.UTC)
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) + " UTC";

            System.out.printf("%s, %s%n", sport, league);
            System.out.printf("\t%s, %s, %d%n", matchName, kickoffTime, matchId);

            JsonNode markets = match.get("markets");
            if (markets == null || markets.isEmpty()) continue;

            for (JsonNode market : markets) {
                String marketName = market.get("name").asText();
                System.out.printf("\t\t%s%n", marketName);

                JsonNode runners = market.get("runners");
                if (runners == null) continue;

                for (JsonNode runner : runners) {
                    String outcome = runner.get("name").asText();
                    double price = runner.get("price").asDouble();
                    long outcomeId = runner.get("id").asLong();

                    System.out.printf("\t\t\t%s, %.2f, %d%n", outcome, price, outcomeId);
                }
            }

            System.out.println();
        }
    }

    private static JsonNode fetchJson(String url) throws Exception {
        try (CloseableHttpClient client = HttpClients.createDefault()) {
            HttpGet get = new HttpGet(url);
            return client.execute(get, response ->
                    mapper.readTree(EntityUtils.toString(response.getEntity())));
        }
    }
}
