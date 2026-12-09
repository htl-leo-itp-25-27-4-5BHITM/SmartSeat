package at.htl.boundary;

import at.htl.repository.SeatRepository;
import at.htl.repository.UserRepository;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.logging.Logger;

import java.net.URI;

@Path("/seat")
public class SeatResource {
    private static final Logger LOG = Logger.getLogger(SeatResource.class);

    @Inject
    SeatRepository seatRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    PasswordHelper passwordHelper;

    public record OccupancyCorrection(String state, String username, String password) {}

    @GET
    @Path("getAllSeats")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getAllSeats() {
        var seats = seatRepository.getAllSeats();
        if (seats == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        return Response.ok().entity(seats).build();
    }

    @GET
    @Path("getFloors")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getFloors() {
        return Response.ok(seatRepository.getAllFloors()).build();
    }

    @GET
    @Path("getSeatsByFloor/{floor}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getSeatsByFloor(@PathParam("floor") String floor) {
        var seats = seatRepository.getSeatByFloor(floor);

        if (seats == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.status(Response.Status.OK).entity(seats).build();
    }

    @GET
    @Path("getUnoccupiedSeatsByFloor/{floor}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getUnoccupiedSeatsByFloor(@PathParam("floor") String floor) {
        var seats = seatRepository.getUnoccupiedByFloor(floor);
        if (seats == -1) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.status(Response.Status.OK).entity(seats).build();
    }

    @GET
    @Path("getUnoccupiedCount")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getUnoccupiedCount() {
        var seats = seatRepository.getUnoccupiedCount();
        if (seats == -1) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.status(Response.Status.OK).entity(seats).build();
    }

    @GET
    @Path("changeStatus/{id}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response changeStatus(@PathParam("id") long id) {
        if (seatRepository.changeStatus(id)) {
            return redirect("../");
        }
        return Response.status(Response.Status.BAD_REQUEST).build();
    }

    @POST
    @Path("{id}/occupancy")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response correctOccupancy(@PathParam("id") long id, OccupancyCorrection correction) {
        if (correction == null || correction.username() == null || correction.password() == null) {
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }
        var administrator = userRepository.getUserByName(correction.username());
        if (administrator == null || !passwordHelper.verifyPassword(correction.password(), administrator.getPassword())) {
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }
        if (!"FREE".equals(correction.state()) && !"OCCUPIED".equals(correction.state())) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
        boolean corrected = seatRepository.correctOccupancy(id, "OCCUPIED".equals(correction.state()));
        LOG.infof("Administrator %d requested occupancy correction for seat %d to %s: %s",
                administrator.getId(), id, correction.state(), corrected ? "applied" : "seat not found");
        return corrected ? Response.noContent().build() : Response.status(Response.Status.NOT_FOUND).build();
    }

    private Response redirect(String path) {
        URI uri = URI.create(path);
        return Response.temporaryRedirect(uri).build();
    }
}
