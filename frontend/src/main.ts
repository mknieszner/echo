import {afterRenderEffect, Component, computed, ElementRef, signal, viewChild} from '@angular/core';
import {bootstrapApplication} from '@angular/platform-browser';

type Message = {role:string,content:string};
type Report = {id:string,rating?:number,product:string,reason:string,duration:number,messages:Message[]};

@Component({selector:'app-root',templateUrl:'./app.html'})
class App {
  config = signal<{product:string,review:boolean,maxResponses:number}|null>(null);
  messages = signal<Message[]>([]);
  score = signal(0);
  readonly waves = Array.from({length:34},(_,i)=>{
    const t=i/33;
    return `M0 ${88+t*92} C225 ${-100+t*210} 395 ${300-t*120} 720 120
      C1010 ${-30+t*80} 1210 ${315-t*290} 1440 ${118-t*74}`;
  });
  reply = signal('');
  busy = signal(false);
  done = signal(false);
  queued = signal(false);
  error = signal('');
  readonly moods = [
    {label:'Bardzo źle', color:'#ffafa4', mouth:'M16 32 Q24 22 32 32'},
    {label:'Źle', color:'#ffc79b', mouth:'M17 31 Q24 26 31 31'},
    {label:'Przeciętnie', color:'#ffe29a', mouth:'M17 29 L31 29'},
    {label:'Dobrze', color:'#bde6cf', mouth:'M16 27 Q24 35 32 27'},
    {label:'Świetnie', color:'#73dfc1', mouth:'M14 26 Q24 40 34 26'}
  ];
  reports = signal<Report[]>([]);
  average = computed(()=>{
    const ratings=this.reports().flatMap(r=>r.rating ? [r.rating] : []);
    return ratings.length ? (ratings.reduce((sum,n)=>sum+n,0)/ratings.length).toLocaleString('pl',{maximumFractionDigits:2}) : '—';
  });
  search = signal('');
  matches = computed(()=>this.reports().filter(r=>r.messages.some(m=>
    m.role==='user' && m.content.toLocaleLowerCase().includes(this.search().trim().toLocaleLowerCase()))));
  completed = computed(()=>this.reports().filter(r=>['USER','AGENT'].includes(r.reason)).length);
  skipped = signal(0);
  private token = crypto.randomUUID();
  enter(e:Event, button:HTMLButtonElement){
    if(e instanceof KeyboardEvent && !e.shiftKey && !e.isComposing){ e.preventDefault(); button.click(); }
  }

  private readonly replyBox = viewChild<ElementRef<HTMLTextAreaElement>>('box');

  constructor() {
    afterRenderEffect(() => {
      if (!this.busy() && !this.done() && !this.error()) {
        this.replyBox()?.nativeElement.focus({preventScroll:true});
      }
    });
    this.load().catch(()=>this.error.set('Nie udało się pobrać danych. Sprawdź połączenie.'));
  }

  async load(){
    const response = await fetch('/api/config',{cache:'no-store'});
    if (!response.ok) throw Error();
    const config = await response.json();
    this.config.set(config);
    if(config.review){
      const res = await fetch('/api/review',{headers:{'X-Feedback':'1'}});
      if(!res.ok) throw Error();
      const rows:string[] = await res.json();
      this.skipped.set(rows.filter(x=>!x).length);
      this.reports.set(rows.filter(Boolean).map(x=>JSON.parse(x)));
    }
  }

  async send(text:string, first=false) {
    if(this.busy() || this.done()) return;
    this.busy.set(true);
    this.error.set('');
    if(!first && text) this.add('user',text);
    try {
      const res = await fetch('/api/turn',{method:'POST',
        headers:{'X-Session':this.token,'Content-Type':'application/json'},
        body: JSON.stringify({text,first,product:this.config()?.product})});
      if(res.status===412) {
        this.error.set('Zmieniono narzędzie w badaniu. Odśwież stronę przed oceną.');
        return;
      }
      if(res.status===502) {
        this.error.set('Konfiguracja rozmowy w Jira jest niedostępna. Spróbuj ponownie później.');
        return;
      }
      if(res.status===503) {
        this.error.set("Kolejka opinii jest pełna. Spróbuj ponownie później.");
        return;
      }
      if(res.status===429) {
        this.error.set('Trwa już 30 rozmów. Spróbuj ponownie za chwilę.');
        return;
      }
      if(res.status===410) {
        this.error.set('Sesja już nie jest aktywna. Nie możemy potwierdzić zapisu.');
        return;
      }
      if(!res.ok || !res.body) throw Error();
      if(first) {
        this.score.set(Number(text));
        this.add("user","Ocena: "+text+"/5");
      }
      const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
      let buffer='', complete=false;
      while(true) {
        const part = await reader.read();
        if(part.done) break;
        buffer+=part.value;
        const events=buffer.split(/\r?\n\r?\n/);
        buffer=events.pop()!;
        for(const event of events) {
          const [name,data] = event.split(/\r?\n/);
          const value = JSON.parse(data.slice(5)).value;
          switch(name.slice(6).trim()){
            case 'delta': this.reply.update(t=>t+value); this.scroll(); break;
            case 'answer': this.reply.set(''); this.add('assistant',value); break;
            case 'queued': complete=true; this.queued.set(true); this.done.set(true); break;
            case 'saved': complete=true; this.done.set(true); break;
            case 'interrupted':
              complete=true; this.done.set(true);
              this.error.set('Asystent przerwał rozmowę z powodu błędu. Dotychczasowe wypowiedzi zostały zapisane.');
              break;
            case 'ready': complete=true; break;
            case 'failed':
              complete=true;
              this.error.set('Brak potwierdzenia zapisu. Ponowimy próbę automatycznie.');
          }
        }
      }
      if(!complete) throw Error();
    } catch { this.error.set('Przerwano połączenie. Nie udało się potwierdzić zapisu.'); }
    finally { this.busy.set(false); this.scroll(); }
  }
  add(role:string,content:string){this.messages.update(m=>[...m,{role,content}]);this.scroll()}
  scroll(){requestAnimationFrame(()=>window.scrollTo(0,document.body.scrollHeight))}
}
bootstrapApplication(App);
