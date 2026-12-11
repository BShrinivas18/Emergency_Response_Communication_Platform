package com.Responder_Service.Service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class DispatchWorker {
    private final DispatchService dispatch;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private org.ercp.hosted.HostedActivityWindow hostedActivity;
    @Scheduled(fixedDelayString="${ercp.dispatch.poll-ms:5000}",initialDelay=10000)
    public void run() {
        if (hostedActivity != null && !hostedActivity.active()) return;
        for(int id:dispatch.due()) {
            try {dispatch.tick(id);} catch(RuntimeException e){log.warn("Dispatch retry pending for incident {}",id,e);}
        }
    }
}
