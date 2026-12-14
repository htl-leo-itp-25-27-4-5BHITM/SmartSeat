package at.htl.boundary;

import at.htl.repository.HistoryRepository;
import at.htl.repository.SeatRepository;
import at.htl.repository.dto.HistoryDTO;
import at.htl.repository.dto.HistorySeatCountDTO;
import at.htl.repository.dto.SeatRenameDTO;
import at.htl.repository.dto.SeatRenameResult;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

@Path("dashboard")
public class DashboardResource {

    @Inject AdminSessions sessions;
    @Inject at.htl.repository.AvailabilityHistory availability;

    @GET
    @Path("sensor-history")
    @Produces(MediaType.APPLICATION_JSON)
    public Response sensorHistory(@CookieParam(AdminSessions.COOKIE) String token, @QueryParam("date") String date) {
        sessions.requireAdmin(token);
        return Response.ok(availability.query(date)).header("Cache-Control", "private, no-store").build();
    }

    @Inject
    SeatRepository seatRepository;

    @Inject
    HistoryRepository historyRepository;

    @POST
    @Path("rename")
    @Transactional
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response renameSeat(SeatRenameDTO dto) {

        SeatRenameResult result = seatRepository.renameSeat(dto);

        return switch (result.status()) {
            case SUCCESS -> Response.ok(result.seats()).build();
            case INVALID -> Response.status(Response.Status.BAD_REQUEST)
                    .entity("Name darf nicht leer sein").build();
            case NOT_FOUND -> Response.status(Response.Status.NOT_FOUND)
                    .entity("Sitzplatz nicht gefunden").build();
            case CONFLICT -> Response.status(Response.Status.CONFLICT)
                    .entity("Name existiert bereits").build();
        };
    }

    @GET
    @Path("duration")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getDuration() {
        return Response.status(Response.Status.OK).entity(seatRepository.getDuration()).build();
    }

    @PUT
    @Transactional
    @Path("duration/{seconds}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response changeDuration(@PathParam("seconds") int seconds) {

        if (seconds > 10) {
            if (seatRepository.changeDuration(seconds)) {
                return Response.status(Response.Status.OK).build();
            }
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        return Response.status(Response.Status.NOT_FOUND).build();
    }

    @GET
    @Path("histories")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getAverageWaitingTimesBySeat() {
        return Response.ok(seatRepository.getAverageWaitingTimesBySeat()).build();
    }

    @GET
    @Path("history/{id}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getHistoryAVGByID(@PathParam("id") long id) {

        var result = seatRepository.getAverageWaitingTimesForId(id);

        if (result == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(result).build();
    }

    @GET
    @Path("/history/count/{date}")
    public Response countHistoryByDate(@PathParam("date") String date) {
        try {
            LocalDate d = LocalDate.parse(date);
            List<HistorySeatCountDTO> seatCountDTOS =
                    seatRepository.countHistoryForDateAndSeat(d);

            return Response.ok(seatCountDTOS).build();

        } catch (DateTimeParseException e) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity("Ungültiges Datumsformat. Erwartet: yyyy-MM-dd")
                    .build();
        }
    }

    @POST
    @Transactional
    @Consumes(MediaType.APPLICATION_JSON)
    @Path("/history/add")
    public Response addHistories(HistoryDTO dto) {
        long status = historyRepository.addHistories(dto);

        return Response
                .status((int) status)
                .build();
    }

    @GET
    @Path("/history/occupancy/live")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getLiveOccupancy() {
        return Response.ok(historyRepository.getLiveOccupancy())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .build();
    }

    @GET
    @Path("/history/occupancy/average")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getAverageOccupancy(@QueryParam("days") String days, @QueryParam("daySet") String daySet) {
        if (!("14".equals(days) || "30".equals(days)) || !("all".equals(daySet) || "weekdays".equals(daySet))) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
        return Response.ok(historyRepository.getAverageOccupancy(Integer.parseInt(days), "weekdays".equals(daySet)))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .build();
    }

    @GET
    @Path("/history/occupancy/{date}")
    public Response getOccupancy(
            @PathParam("date") String date) {
        try {
            LocalDate d = LocalDate.parse(date);
            return Response.ok().entity(historyRepository.getOccupancyForDate(d)).build();
        } catch (DateTimeParseException e) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity("Ungültiges Datumsformat. Erwartet: yyyy-MM-dd")
                    .build();
        }
    }
}
