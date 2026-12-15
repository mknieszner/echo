package pl.feedback;

import com.microsoft.copilot.CopilotSession;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;
import java.nio.file.*;
import java.security.PublicKey;
import java.security.cert.CertificateFactory;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

@RestController
@Profile("collector")
class Collector {
    record Message(String role, String content) {}
    record Turn(String text, Boolean first, String product) {}
    static class Chat {
        final String id = UUID.randomUUID().toString();
        final AtomicBoolean busy = new AtomicBoolean();
        final List<Message> messages = new ArrayList<>();
        final Instant started = Instant.now();
        volatile Instant touched = started;
        final Campaign campaign;
        int rating;
        int responses;
        Chat(Campaign campaign) { this.campaign = campaign; }
        CopilotSession session;
        String reason;
        byte[] pending;
        boolean disposed;
    }
    private final Map<UUID,Chat> chats = new ConcurrentHashMap<>();
    private final Interview ai;
    private final UploadQueue uploads;
    private final PublicKey key;
    private final JsonMapper mapper;
    private final CampaignSource campaigns;
    private final int maxResponses;
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(Collector.class);

    Collector(Interview ai, UploadQueue uploads, Environment env, JsonMapper mapper, CampaignSource campaigns) throws Exception {
        this.ai = ai;
        this.uploads = uploads;
        this.mapper = mapper;
        this.campaigns = campaigns;
        maxResponses = env.getRequiredProperty("feedback.max-responses", Integer.class);
        if (maxResponses < 1) throw new IllegalArgumentException("feedback.max-responses must be positive");
        try (var in = Files.newInputStream(Path.of(env.getProperty("CERT_FILE","public.crt")))) {
            key = CertificateFactory.getInstance("X.509").generateCertificate(in).getPublicKey();
            Envelope.seal(key,new byte[0]);
        }
    }

    @GetMapping("/api/config")
    ResponseEntity<Map<String,Object>> config() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(Map.of("review",false,"product",campaigns.load().product(),"maxResponses",maxResponses));
    }

    synchronized Chat acquire(UUID token, Campaign campaign) {
        Chat chat = chats.get(token);
        if (chat == null) {
            if (campaign==null) throw new ResponseStatusException(HttpStatus.GONE);
            if (chats.size() >= 30) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
            if (!uploads.reserve()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            chat = new Chat(campaign);
            chat.busy.set(true);
            chats.put(token,chat);
            return chat;
        }
        if (campaign!=null || !chat.busy.compareAndSet(false,true)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (chats.get(token)!=chat) throw new ResponseStatusException(HttpStatus.GONE);
        return chat;
    }

    @PostMapping(value="/api/turn",produces="text/event-stream",consumes="application/json")
    SseEmitter turn(@RequestHeader("X-Session") UUID token, @RequestBody Turn turn) {
        if (turn.text()==null || turn.text().length()>2000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        boolean start = Boolean.TRUE.equals(turn.first());
        if (start && !turn.text().matches("[1-5]")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        boolean finish = !start && turn.text().isBlank();
        // Keep Jira I/O outside the session admission lock.
        var campaign = start ? campaigns.load() : null;
        if (start && turn.product()!=null && !campaign.product().equals(turn.product()))
            throw new ResponseStatusException(HttpStatus.PRECONDITION_FAILED);
        var chat = acquire(token,campaign);
        var out = new SseEmitter(180000L);
        Thread.startVirtualThread(() -> {
            try {
                if (finish || chat.reason!=null) {
                    save(token,chat,"USER",out);
                    return;
                }
                if (start) {
                    chat.rating = Integer.parseInt(turn.text());
                    chat.messages.add(new Message("user","Ocena: " + chat.rating + "/5"));
                    chat.session = ai.open(chat.id,chat.campaign.systemMessage());
                } else {
                    chat.messages.add(new Message("user",turn.text()));
                }
                String input = start ? chat.campaign.opening(chat.rating) : turn.text();
                String reply = ai.reply(chat.session,input,delta -> emit(out,"delta",delta));
                String answer = reply.replace("[END]","").strip();
                chat.messages.add(new Message("assistant",answer));
                emit(out,"answer",answer);
                chat.responses++;
                if (reply.strip().endsWith("[END]") || chat.responses >= maxResponses) {
                    save(token,chat,"AGENT",out);
                } else emit(out,"ready","ok");
            } catch (Exception ex) {
                log.warn("Turn failed at {} ({})",chat.reason==null?"model":"storage",ex.getClass().getSimpleName());
                if (chat.reason==null) {
                    chat.reason="INTERRUPTED";
                    try {
                        save(token,chat,"INTERRUPTED",out);
                    } catch (Exception storageFailure) {
                        emit(out,"failed","storage");
                    }
                } else emit(out,"failed","storage");
            } finally {
                chat.touched = Instant.now();
                chat.busy.set(false);
                out.complete();
            }
        });
        return out;
    }

    private void emit(SseEmitter out,String event,String value) {
        try { out.send(SseEmitter.event().name(event).data(Map.of("value",value), MediaType.APPLICATION_JSON)); }
        catch (Exception ignored) { /* Continue collecting after browser disconnect. */ }
    }

    private void save(UUID token,Chat c,String reason,SseEmitter out) throws Exception {
        if (c.reason==null) c.reason=reason;
        if (c.pending==null) {
            c.pending = Envelope.seal(key,mapper.writeValueAsBytes(Map.of(
                "schemaVersion",2,"rating",c.rating,"product",c.campaign.product(),"id",c.id,"messages",c.messages,
                "duration",Duration.between(c.started,"TIMEOUT".equals(c.reason)?c.touched:Instant.now()).toSeconds(),"reason",c.reason)));
            c.messages.clear();
        }
        if (!c.disposed) {
            try { ai.dispose(c.id,c.session); }
            catch (Exception e) { log.warn("SDK session cleanup failed"); }
            c.session=null;
            c.disposed=true;
        }
        var ack = uploads.submit("feedback-"+c.id+".enc",c.pending);
        chats.remove(token,c);
        if (out!=null) {
            boolean confirmed = ack.completeOnTimeout(false,5,TimeUnit.SECONDS).join();
            String success = "INTERRUPTED".equals(c.reason) ? "interrupted" : "saved";
            emit(out,confirmed ? success : "queued","ok");
        }
    }

    @Scheduled(fixedDelay=30000)
    void sweep() {
        chats.forEach((token,c)->{
            if (!c.busy.compareAndSet(false,true)) return;
            Thread.startVirtualThread(()->{
                try {
                    if (chats.get(token)==c && (c.reason!=null || c.touched.plusSeconds(900).isBefore(Instant.now())))
                        save(token,c,"TIMEOUT",null);
                } catch (Exception ex) { log.warn("Pending upload, retry in 30 seconds"); }
                finally { c.busy.set(false); }
            });
        });
    }
}
