package io.quarkusdroneshop.production;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkusdroneshop.production.domain.Approval;
import io.quarkusdroneshop.production.domain.Equipment;
import io.quarkusdroneshop.production.domain.Part;
import io.quarkusdroneshop.production.publish.Relay;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 承認画面と、部品カタログの更新。operator ロールが必要。 */
@Path("/")
@RolesAllowed("operator")
public class AdminResource {

    @Inject
    ProductionEngine engine;

    @Inject
    Relay relay;

    @Inject
    Template admin;

    public record PartUpdate(BigDecimal price, int extraSeconds, boolean active) {
    }

    @GET
    @Path("admin")
    @Produces(MediaType.TEXT_HTML)
    public String page() {
        return QuarkusTransaction.requiringNew().call(() -> {
            TemplateInstance page = admin
                    .data("approvals", Approval.list("decision is null order by createdAt"))
                    .data("equipment", Equipment.list("order by station"))
                    .data("parts", Part.list("order by partId"));
            return page.render();
        });
    }

    @POST
    @Path("admin/approvals/{id}")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response decide(@PathParam("id") UUID id, @FormParam("decision") String decision,
                           @HeaderParam("Sec-Fetch-Site") String site) {
        sameOrigin(site);
        run(() -> engine.decide(id, decision, Instant.now()));
        return back();
    }

    @POST
    @Path("admin/parts/{partId}")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response editPart(@PathParam("partId") String partId, @FormParam("price") BigDecimal price,
                             @FormParam("extraSeconds") int extraSeconds, @FormParam("active") String active,
                             @HeaderParam("Sec-Fetch-Site") String site) {
        sameOrigin(site);
        run(() -> engine.updatePart(partId, price, extraSeconds, active != null, Instant.now()));
        return back();
    }

    @GET
    @Path("api/parts")
    @Produces(MediaType.APPLICATION_JSON)
    public List<Part> parts() {
        return QuarkusTransaction.requiringNew().call(() -> Part.list("order by partId"));
    }

    @PUT
    @Path("api/parts/{partId}")
    @Consumes(MediaType.APPLICATION_JSON)
    public void updatePart(@PathParam("partId") String partId, PartUpdate update,
                           @HeaderParam("Sec-Fetch-Site") String site) {
        sameOrigin(site);
        run(() -> engine.updatePart(partId, update.price(), update.extraSeconds(), update.active(), Instant.now()));
    }

    private void run(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new BadRequestException(e.getMessage());
        }
        relay.flush();
    }

    /** 他のサイトから送らせる操作 (CSRF) を拒否する。 */
    private static void sameOrigin(String site) {
        if (site != null && !site.equals("same-origin") && !site.equals("none")) {
            throw new ForbiddenException();
        }
    }

    private static Response back() {
        return Response.seeOther(URI.create("/admin")).build();
    }
}
