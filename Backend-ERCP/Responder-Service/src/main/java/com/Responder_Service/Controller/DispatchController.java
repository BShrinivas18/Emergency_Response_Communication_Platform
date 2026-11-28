package com.Responder_Service.Controller;

import com.Responder_Service.Service.DispatchService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/responders")
@RequiredArgsConstructor
public class DispatchController {
    private final DispatchService dispatch;
    @GetMapping("/dispatch/alerts") public List<java.util.Map<String,Object>> alerts(){return dispatch.alerts();}
    @GetMapping("/dispatch/cases") public List<DispatchService.Case> cases(){return dispatch.cases();}
    @GetMapping("/dispatch/cases/{id}") public DispatchService.Detail detail(@PathVariable int id){return dispatch.detail(id);}
    @PostMapping("/dispatch/cases/{id}/actions")
    public DispatchService.Detail command(@PathVariable int id,@RequestBody DispatchService.Command cmd,@RequestHeader("X-ERCP-Actor") String actor){
        dispatch.command(id,cmd,actor); return dispatch.detail(id);
    }
    @GetMapping("/{id}/activity") public List<java.util.Map<String,Object>> activity(@PathVariable int id){return dispatch.activity(id);}
    @GetMapping("/{id}/offers") public List<DispatchService.Slot> offers(@PathVariable int id){return dispatch.offers(id);}
    @PostMapping("/{id}/offers/{slot}") public void reply(@PathVariable int id,@PathVariable long slot,@RequestBody DispatchService.Reply cmd,@RequestHeader("X-ERCP-Actor") String actor){
        dispatch.reply(id,slot,cmd,actor);
    }
}
